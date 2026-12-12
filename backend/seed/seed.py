"""Familia de demo din 00-MASTER §3.

    python -m seed.seed           # adaugă doar ce lipsește (se poate rula de oricâte ori)
    python -m seed.seed --reset   # golește toate tabelele, inclusiv domain_verdicts, și reface seed-ul

Valorile enumerărilor se scriu ca `.value` (text), cum le citește restul codului.
"""

from __future__ import annotations

import argparse
from collections.abc import Sequence
from datetime import datetime
from typing import Any

from sqlalchemy import text
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import Role, SignalType
from app.db import (
    Base,
    ConsentGrant,
    Family,
    Invite,
    Member,
    SupportLink,
    init_db,
    session_scope,
    utcnow,
)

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

# Reutilizabile (max_uses null), legate de membrii de mai sus.
INVITES: tuple[dict[str, Any], ...] = tuple(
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
    for code, member in zip(("MARIA1", "ANDREI1", "IOANA1"), MEMBERS, strict=True)
)

_TABLES: tuple[tuple[type[Base], tuple[dict[str, Any], ...]], ...] = (
    (Family, FAMILIES),
    (Member, MEMBERS),
    (SupportLink, SUPPORT_LINKS),
    (ConsentGrant, CONSENT_GRANTS),
    (Invite, INVITES),
)


def reset_all(db: Session) -> None:
    """Golește toate tabelele din metadata (familie, semnale, outbox, jurnal, scut)."""
    names = ", ".join(table.name for table in Base.metadata.sorted_tables)
    db.execute(text(f"TRUNCATE TABLE {names} RESTART IDENTITY CASCADE"))


def seed_family(db: Session) -> dict[str, int]:
    """Inserează rândurile care lipsesc; cele existente rămân neatinse. Întoarce câte au intrat."""
    now = utcnow()
    conn = db.connection()
    inserted: dict[str, int] = {}
    for model, rows in _TABLES:
        table = model.__table__
        values = [_with_timestamps(model, row, now) for row in rows]
        # RETURNING numără rândurile inserate (rowcount este -1 cu psycopg 3 aici).
        statement = (
            insert(table).values(values).on_conflict_do_nothing().returning(*table.primary_key)
        )
        inserted[table.name] = len(conn.execute(statement).all())
    return inserted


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
    args = parser.parse_args(argv)

    init_db()
    with session_scope() as db:
        if args.reset:
            reset_all(db)
        inserted = seed_family(db)

    summary = ", ".join(f"{table} +{count}" for table, count in inserted.items())
    prefix = "seed --reset" if args.reset else "seed"
    print(f"{prefix}: {summary}")


if __name__ == "__main__":
    main()
