"""Contactul în familie (agentul Legătură): când au interacționat ultima dată doi membri.

Doar ora, fără conținut și fără tipul interacțiunii. Se actualizează numai la interacțiuni care
există deja în zona familiei:
- o cerere de ajutor preluată (`accept`), între omul de sprijin și titular;
- o propunere PROPOSAL confirmată cu „Am vorbit”, între destinatar și titular;
- „Am sunat” pe sugestia Legăturii, între om și cel sugerat.

Perechea se scrie în ordine canonică (`member_a` < `member_b`). Funcțiile nu fac commit.
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import datetime

from sqlalchemy import func, or_, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.db_connection import FamilyContact


def canonical(first: str, second: str) -> tuple[str, str]:
    return (first, second) if first < second else (second, first)


def touch_contact(db: Session, first: str, second: str, now: datetime) -> None:
    """Contactul dintre doi membri devine `now` (nu coboară o oră mai nouă). Nimic pentru același om."""
    if first == second:
        return
    member_a, member_b = canonical(first, second)
    statement = insert(FamilyContact).values(member_a=member_a, member_b=member_b, last_at=now)
    db.execute(
        statement.on_conflict_do_update(
            index_elements=[FamilyContact.member_a, FamilyContact.member_b],
            set_={"last_at": func.greatest(FamilyContact.last_at, statement.excluded.last_at)},
        )
    )


def last_contacts(db: Session, member_id: str, others: Iterable[str]) -> dict[str, datetime]:
    """Ultimul contact al lui `member_id` cu fiecare dintre `others` (lipsește dacă nu există)."""
    wanted = frozenset(others) - {member_id}
    if not wanted:
        return {}
    rows = db.execute(
        select(FamilyContact.member_a, FamilyContact.member_b, FamilyContact.last_at).where(
            or_(FamilyContact.member_a == member_id, FamilyContact.member_b == member_id)
        )
    )
    contacts: dict[str, datetime] = {}
    for member_a, member_b, last_at in rows:
        other = member_b if member_a == member_id else member_a
        if other in wanted:
            contacts[other] = last_at
    return contacts
