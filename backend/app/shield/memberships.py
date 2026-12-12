"""Apartenența domeniilor la liste (`shield_list_entries`): cine e în ONJN, din ce listă vine un verdict.

Numele unei liste este numele fișierului din `seed/shield/` fără `.txt` (`onjn`, `gambling_test`,
`adult_test`). Funcțiile sunt sincrone, primesc Session; apelantul face commit.
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import datetime
from pathlib import PurePath

from sqlalchemy import delete, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.db_shield_lists import ListOrigin, ShieldListMembership
from app.shield.names import suffix_candidates

ONJN_LIST = "onjn"
_BATCH = 1000


def list_name(file_name: str) -> str:
    """`onjn.txt` → `onjn`."""
    return PurePath(file_name).stem


def domains_in_list(db: Session, name: str) -> frozenset[str]:
    return frozenset(
        db.scalars(select(ShieldListMembership.domain).where(ShieldListMembership.list_name == name))
    )


def lists_by_domain(db: Session, domains: Iterable[str]) -> dict[str, tuple[str, ...]]:
    """Pentru fiecare domeniu, listele în care apare exact (fără sufixe), în ordine alfabetică."""
    wanted = tuple(set(domains))
    if not wanted:
        return {}
    rows = db.execute(
        select(ShieldListMembership.domain, ShieldListMembership.list_name)
        .where(ShieldListMembership.domain.in_(wanted))
        .order_by(ShieldListMembership.domain, ShieldListMembership.list_name)
    ).all()
    found: dict[str, tuple[str, ...]] = {}
    for domain, name in rows:
        found[domain] = (*found.get(domain, ()), name)
    return found


def onjn_match(db: Session, key: str) -> str | None:
    """Intrarea ONJN care acoperă domeniul (el însuși sau un domeniu-părinte), sau None."""
    candidates = suffix_candidates(key)
    hits = frozenset(
        db.scalars(
            select(ShieldListMembership.domain).where(
                ShieldListMembership.list_name == ONJN_LIST,
                ShieldListMembership.domain.in_(candidates),
            )
        )
    )
    return next((domain for domain in candidates if domain in hits), None)


def insert_memberships(
    db: Session, name: str, domains: Iterable[str], origin: ListOrigin, now: datetime
) -> int:
    """Adaugă intrările care lipsesc; cele existente rămân neatinse. Întoarce câte au intrat."""
    rows = [
        {"list_name": name, "domain": domain, "origin": origin.value, "added_at": now}
        for domain in sorted(set(domains))
    ]
    table = ShieldListMembership.__table__
    inserted = 0
    for start in range(0, len(rows), _BATCH):
        statement = (
            insert(table)
            .values(rows[start:start + _BATCH])
            .on_conflict_do_nothing()
            .returning(table.c.domain)
        )
        inserted += len(db.execute(statement).all())
    return inserted


def delete_memberships(db: Session, name: str, domains: Iterable[str]) -> None:
    ordered = sorted(set(domains))
    for start in range(0, len(ordered), _BATCH):
        db.execute(
            delete(ShieldListMembership).where(
                ShieldListMembership.list_name == name,
                ShieldListMembership.domain.in_(ordered[start:start + _BATCH]),
            )
        )


def in_any_list(db: Session, domains: Iterable[str]) -> frozenset[str]:
    """Care dintre domenii mai apar în cel puțin o listă."""
    wanted = tuple(set(domains))
    if not wanted:
        return frozenset()
    return frozenset(
        db.scalars(
            select(ShieldListMembership.domain)
            .where(ShieldListMembership.domain.in_(wanted))
            .distinct()
        )
    )

