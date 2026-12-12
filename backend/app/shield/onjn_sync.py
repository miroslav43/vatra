"""Lista ONJN ținută la zi pe server: descarcă lista oficială, compară, aplică diferența.

    python -m app.shield.onjn_sync --once                 # de la ONJN_LIST_URL
    python -m app.shield.onjn_sync --once --file cale     # dintr-un fișier (verificare fără rețea)

Worker-ul o rulează singur la fiecare ONJN_SYNC_HOURS (`app/worker/onjn_job.py`).

Ce se aplică, față de intrările `onjn` din `shield_list_entries`:
- domeniile noi → intrare `onjn` (origin SYNC) și verdict LIST `gambling`, încredere 1, fără
  expirare (înlocuiește un verdict AI sau REVIEW: lista oficială bate modelul și omul);
- domeniile scoase → intrarea `onjn` dispare; dacă domeniul nu e în altă listă și verdictul lui
  e tot LIST (nu REVIEW), verdictul devine `none` și nu mai blochează. Telefoanele îl primesc
  în `remove` la `GET /shield/lists` (vezi `lists.phone_relevant`).

Siguranța: dacă descărcarea eșuează, dacă lista nouă are sub 50% din cea curentă sau dacă baza
nu are încă lista (seed nerulat), nu se aplică nimic și în log apare un avertisment. Logul are
doar numere și coduri: niciun domeniu, niciun URL.
"""

from __future__ import annotations

import argparse
import logging
import sys
import time
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

from sqlalchemy import or_, text, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.config_shield import shield_settings
from app.contracts import Category, VerdictSource
from app.db import DomainVerdict, session_scope, utcnow
from app.db_shield_lists import ListOrigin
from app.shield.lists import parse_domain_text
from app.shield.memberships import (
    ONJN_LIST,
    delete_memberships,
    domains_in_list,
    in_any_list,
    insert_memberships,
)
from app.shield.onjn_fetch import ListDownloadError, download_list

log = logging.getLogger("vatra.shield.onjn_sync")

MIN_KEEP_RATIO = 0.5  # sub atât din lista curentă, lista nouă e suspectă: nu se aplică
_LOCK_KEY = 0x6F6E6A6E  # „onjn”: o singură sincronizare odată (worker și comanda manuală)
_BATCH = 1000
_QUIET_LOGGERS = ("httpx", "httpcore")


@dataclass(frozen=True)
class SyncResult:
    outcome: str  # applied | unchanged | download_failed | no_baseline | too_small
    current: int  # domenii `onjn` în bază, înainte
    total: int  # domenii în lista nouă
    added: int = 0
    removed: int = 0
    unblocked: int = 0  # dintre cele scoase, câte nu mai blochează (nu erau în altă listă sau REVIEW)

    @property
    def ok(self) -> bool:
        return self.outcome in ("applied", "unchanged")


def _refusal(current: frozenset[str], new: frozenset[str]) -> str | None:
    if not current:
        return "no_baseline"
    if len(new) < len(current) * MIN_KEEP_RATIO:
        return "too_small"
    return None


def _add(db: Session, added: frozenset[str], now: datetime) -> None:
    insert_memberships(db, ONJN_LIST, added, ListOrigin.SYNC, now)
    table = DomainVerdict.__table__
    rows = [
        {
            "domain": domain,
            "category": Category.GAMBLING.value,
            "confidence": 1.0,
            "source": VerdictSource.LIST.value,
            "decided_at": now,
            "expires_at": None,
        }
        for domain in sorted(added)
    ]
    for start in range(0, len(rows), _BATCH):
        statement = insert(table).values(rows[start:start + _BATCH])
        statement = statement.on_conflict_do_update(
            index_elements=[table.c.domain],
            set_={name: statement.excluded[name] for name in
                  ("category", "confidence", "source", "decided_at", "expires_at")},
            # un rând LIST care blochează deja (din altă listă) rămâne cum e
            where=or_(
                table.c.source != VerdictSource.LIST.value,
                table.c.category == Category.NONE.value,
            ),
        )
        db.execute(statement)


def _remove(db: Session, removed: frozenset[str], now: datetime) -> int:
    delete_memberships(db, ONJN_LIST, removed)
    lifted = sorted(removed - in_any_list(db, removed))
    unblocked = 0
    for start in range(0, len(lifted), _BATCH):
        result = db.execute(
            update(DomainVerdict)
            .where(
                DomainVerdict.domain.in_(lifted[start:start + _BATCH]),
                DomainVerdict.source == VerdictSource.LIST.value,  # REVIEW rămâne decizia omului
            )
            .values(category=Category.NONE.value, confidence=0.0, decided_at=now, expires_at=None)
            .returning(DomainVerdict.domain)
        )
        unblocked += len(result.all())
    return unblocked


def apply_list(new: frozenset[str], now: datetime | None = None) -> SyncResult:
    """Compară lista nouă cu intrările `onjn` din bază și aplică diferența (o tranzacție)."""
    now = now or utcnow()
    with session_scope() as db:
        db.execute(text("SELECT pg_advisory_xact_lock(:key)"), {"key": _LOCK_KEY})
        current = domains_in_list(db, ONJN_LIST)
        refusal = _refusal(current, new)
        if refusal is not None:
            return SyncResult(refusal, len(current), len(new))
        added, removed = new - current, current - new
        if not added and not removed:
            return SyncResult("unchanged", len(current), len(new))
        _add(db, added, now)
        unblocked = _remove(db, removed, now)
    return SyncResult("applied", len(current), len(new), len(added), len(removed), unblocked)


def _load(source_file: Path | None) -> tuple[frozenset[str], int]:
    raw = source_file.read_text(encoding="utf-8") if source_file else download_list(
        shield_settings.onjn_list_url
    )
    domains, rejected = parse_domain_text(raw)
    return frozenset(domains), rejected


def _log(result: SyncResult, rejected: int, started: float) -> None:
    ms = int((time.monotonic() - started) * 1000)
    if result.ok:
        log.info(
            "shield.onjn_sync outcome=%s added=%d removed=%d unblocked=%d total=%d "
            "previous=%d rejected_lines=%d ms=%d",
            result.outcome, result.added, result.removed, result.unblocked, result.total,
            result.current, rejected, ms,
        )
    else:
        log.warning(
            "shield.onjn_sync_refused reason=%s new=%d current=%d rejected_lines=%d ms=%d",
            result.outcome, result.total, result.current, rejected, ms,
        )


def run_once(source_file: Path | None = None) -> SyncResult:
    """O sincronizare: descarcă (sau citește fișierul), compară, aplică. Nu ridică la eșec."""
    started = time.monotonic()
    try:
        new, rejected = _load(source_file)
    except ListDownloadError as exc:
        log.warning("shield.onjn_sync_refused reason=download_failed error=%s", exc.reason)
        return SyncResult("download_failed", 0, 0)
    except (OSError, UnicodeDecodeError) as exc:
        log.warning("shield.onjn_sync_refused reason=read_failed error=%s", type(exc).__name__)
        return SyncResult("download_failed", 0, 0)
    result = apply_list(new)
    _log(result, rejected, started)
    return result


_SUMMARY = {
    "applied": "aplicat",
    "unchanged": "nicio schimbare",
    "download_failed": "descărcarea a eșuat; nimic schimbat",
    "no_baseline": "baza nu are încă lista ONJN (rulează întâi seed); nimic schimbat",
    "too_small": "lista nouă are sub 50% din cea curentă; nimic schimbat",
}


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="python -m app.shield.onjn_sync", description="Sincronizează lista neagră ONJN."
    )
    parser.add_argument("--once", action="store_true", help="o singură sincronizare, acum")
    parser.add_argument("--file", type=Path, help="citește lista din fișier în loc de ONJN_LIST_URL")
    args = parser.parse_args(argv)
    if not args.once:
        parser.error("folosește --once (sincronizarea periodică o face worker-ul)")
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    for name in _QUIET_LOGGERS:
        logging.getLogger(name).setLevel(logging.WARNING)
    result = run_once(args.file)
    print(
        f"onjn: {_SUMMARY.get(result.outcome, result.outcome)}; în bază {result.current}, "
        f"în lista nouă {result.total}; +{result.added} −{result.removed} "
        f"(nu mai blochează: {result.unblocked})"
    )
    return 0 if result.ok else 1


if __name__ == "__main__":
    sys.exit(main())
