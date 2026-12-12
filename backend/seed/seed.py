"""Familia de demo din 00-MASTER §3.

    python -m seed.seed           # adaugă doar ce lipsește (se poate rula de oricâte ori)
    python -m seed.seed --reset   # golește toate tabelele, inclusiv domain_verdicts, și reface seed-ul

Valorile enumerărilor se scriu ca `.value` (text), cum le citește restul codului.
"""

from __future__ import annotations

import argparse
import secrets
from collections.abc import Sequence
from datetime import datetime
from pathlib import Path
from typing import Any

from sqlalchemy import delete, select, text, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import Category, Role, SignalType, VerdictSource
from app.db import (
    Base,
    ConsentGrant,
    Device,
    DomainVerdict,
    Family,
    Invite,
    Member,
    SupportLink,
    init_db,
    session_scope,
    utcnow,
)
from app.db_shield_lists import ListOrigin
from app.shield.lists import LIST_SOURCES, read_domain_file
from app.shield.memberships import insert_memberships, list_name

FAMILY_ID = "fam_pop"

FAMILIES: tuple[dict[str, Any], ...] = (
    {"id": FAMILY_ID, "name": "Familia Pop", "time_zone": "Europe/Bucharest"},
)

MEMBERS: tuple[dict[str, Any], ...] = tuple(
    {"id": member_id, "family_id": FAMILY_ID, "display_name": name, "role": role.value, "is_minor": minor}
    for member_id, name, role, minor in (
        ("mem_maria", "Bunica Maria", Role.ELDER, False),
        ("mem_andrei", "Andrei", Role.MINOR, True),
        ("mem_ioana", "Ioana", Role.ADULT, False),
    )
)

SUPPORT_LINKS: tuple[dict[str, Any], ...] = (
    {"supported_id": "mem_maria", "helper_id": "mem_andrei", "priority": 1, "active": True},
    {"supported_id": "mem_maria", "helper_id": "mem_ioana", "priority": 2, "active": True},
)

CONSENT_GRANTS: tuple[dict[str, Any], ...] = tuple(
    {
        "id": f"grt_maria_{recipient}",
        "owner_id": "mem_maria",
        "recipient_id": f"mem_{recipient}",
        "signal_type": SignalType.HELP_REQUEST.value,
        "auto_send": True,
        "version": 1,
        "expires_at": None,
        "revoked_at": None,
    }
    for recipient in ("andrei", "ioana")
)

# Codurile fixe de demo merg doar local. Pe serverul public: `--codes random`, care
# generează coduri greu de ghicit și le afișează o singură dată operatorului.
DEMO_CODES: tuple[str, ...] = ("MARIA1", "ANDREI1", "IOANA1")
_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # fără 0/O și 1/I, ca să se tasteze ușor
_RANDOM_CODE_LENGTH = 10


def random_codes() -> tuple[str, ...]:
    return tuple(
        "".join(secrets.choice(_CODE_ALPHABET) for _ in range(_RANDOM_CODE_LENGTH))
        for _ in MEMBERS
    )


def invites(codes: Sequence[str]) -> tuple[dict[str, Any], ...]:
    """Reutilizabile (max_uses null, pentru reinstalări), legate de membrii de mai sus."""
    return tuple(
        {
            "code": code,
            "family_id": FAMILY_ID,
            "role": member["role"],
            "display_name": member["display_name"],
            "member_id": member["id"],
            "expires_at": None,
            "max_uses": None,
            "uses": 0,
        }
        for code, member in zip(codes, MEMBERS, strict=True)
    )


def _tables(codes: Sequence[str]) -> tuple[tuple[type[Base], tuple[dict[str, Any], ...]], ...]:
    return (
        (Family, FAMILIES),
        (Member, MEMBERS),
        (SupportLink, SUPPORT_LINKS),
        (ConsentGrant, CONSENT_GRANTS),
        (Invite, invites(codes)),
    )


def reset_all(db: Session) -> None:
    """Golește toate tabelele din metadata (familie, semnale, outbox, jurnal, scut)."""
    names = ", ".join(table.name for table in Base.metadata.sorted_tables)
    db.execute(text(f"TRUNCATE TABLE {names} RESTART IDENTITY CASCADE"))


def seed_family(db: Session, codes: Sequence[str] = DEMO_CODES) -> dict[str, int]:
    """Inserează rândurile care lipsesc; cele existente rămân neatinse. Întoarce câte au intrat."""
    now = utcnow()
    conn = db.connection()
    inserted: dict[str, int] = {}
    for model, rows in _tables(codes):
        table = model.__table__
        values = [_with_timestamps(model, row, now) for row in rows]
        # RETURNING numără rândurile inserate (rowcount este -1 cu psycopg 3 aici).
        statement = (
            insert(table).values(values).on_conflict_do_nothing().returning(*table.primary_key)
        )
        inserted[table.name] = len(conn.execute(statement).all())
    return inserted


SHIELD_DIR = Path(__file__).resolve().parent / "shield"
_SHIELD_BATCH = 1000


ListFile = tuple[str, Category, tuple[str, ...]]


def _read_lists() -> tuple[ListFile, ...]:
    """Fișierele din seed/shield/: (nume, categorie, domenii unice)."""
    files: list[ListFile] = []
    for file_name, category in LIST_SOURCES:
        domains, rejected = read_domain_file(SHIELD_DIR / file_name)
        if rejected:
            print(f"seed: {file_name}: {rejected} linii respinse (nu sunt domenii valide)")
        files.append((file_name, category, domains))
    return tuple(files)


def _shield_rows(lists: tuple[ListFile, ...], now: datetime) -> list[dict[str, Any]]:
    """Domeniile din seed/shield/*.txt; un domeniu aflat în două liste intră o singură dată."""
    rows: dict[str, dict[str, Any]] = {}
    for _file_name, category, domains in lists:
        for domain in domains:
            rows.setdefault(domain, {
                "domain": domain,
                "category": category.value,
                "confidence": 1.0,
                "source": VerdictSource.LIST.value,
                "decided_at": now,
                "expires_at": None,
            })
    return list(rows.values())


def seed_shield(db: Session) -> int:
    """Listele scutului în domain_verdicts (source=LIST, încredere 1,0, fără expirare) și în
    shield_list_entries (din ce fișier vine fiecare domeniu, origin=SEED).

    Idempotent: un rând LIST existent rămâne neatins; un verdict AI/REVIEW pentru un domeniu
    aflat acum într-o listă devine LIST (regula bate modelul). Întoarce câte rânduri au intrat.
    """
    table = DomainVerdict.__table__
    now = utcnow()
    lists = _read_lists()
    rows = _shield_rows(lists, now)
    conn = db.connection()
    changed = 0
    for start in range(0, len(rows), _SHIELD_BATCH):
        statement = insert(table).values(rows[start:start + _SHIELD_BATCH])
        statement = statement.on_conflict_do_update(
            index_elements=[table.c.domain],
            set_={name: statement.excluded[name] for name in
                  ("category", "confidence", "source", "decided_at", "expires_at")},
            where=table.c.source != VerdictSource.LIST.value,
        ).returning(table.c.domain)
        changed += len(conn.execute(statement).all())
    _seed_memberships(db, lists, now)
    return changed


def _seed_memberships(db: Session, lists: tuple[ListFile, ...], now: datetime) -> None:
    """Apartenența la liste. Un domeniu scos din ONJN de sincronizare (rând LIST cu categoria
    `none`) nu primește înapoi intrarea: seed-ul nu reînvie ce a scos lista oficială."""
    lifted = frozenset(
        db.scalars(
            select(DomainVerdict.domain).where(
                DomainVerdict.source == VerdictSource.LIST.value,
                DomainVerdict.category == Category.NONE.value,
            )
        )
    )
    for file_name, _category, domains in lists:
        kept = (domain for domain in domains if domain not in lifted)
        insert_memberships(db, list_name(file_name), kept, ListOrigin.SEED, now)


def _with_timestamps(model: type[Base], row: dict[str, Any], now: datetime) -> dict[str, Any]:
    if "created_at" in model.__table__.columns:
        return {**row, "created_at": now}
    return dict(row)


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m seed.seed", description="Familia de demo Vatra.")
    parser.add_argument(
        "--reset",
        action="store_true",
        help="golește toate tabelele (inclusiv domain_verdicts), apoi reface seed-ul",
    )
    parser.add_argument(
        "--codes",
        choices=("demo", "random"),
        default="demo",
        help="demo = MARIA1/ANDREI1/IOANA1 (doar local); random = coduri noi, pentru serverul public",
    )
    args = parser.parse_args(argv)
    codes = random_codes() if args.codes == "random" else DEMO_CODES

    init_db()
    with session_scope() as db:
        if args.reset:
            reset_all(db)
        elif args.codes == "random":
            # codurile vechi (inclusiv cele de demo) nu mai trebuie să meargă, iar dispozitivele
            # intrate cu ele se deconectează: telefoanele intră din nou cu codurile noi
            db.execute(delete(Invite))
            db.execute(
                update(Device)
                .where(Device.member_id.in_([m["id"] for m in MEMBERS]), Device.revoked_at.is_(None))
                .values(revoked_at=utcnow(), push_token=None)
            )
        inserted = seed_family(db, codes)
        shield_rows = seed_shield(db)

    summary = ", ".join(f"{table} +{count}" for table, count in inserted.items())
    prefix = "seed --reset" if args.reset else "seed"
    print(f"{prefix}: {summary}, domain_verdicts (LIST) +{shield_rows}")
    if args.codes == "random":
        names = ", ".join(
            f"{member['display_name']}: {code}" for member, code in zip(MEMBERS, codes, strict=True)
        )
        print(f"coduri de invitație (notează-le acum, nu se mai afișează): {names}")
        print("dispozitivele vechi ale familiei de demo sunt deconectate; intrați din nou cu codurile noi")


if __name__ == "__main__":
    main()
