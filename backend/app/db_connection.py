"""Tabelele noi din coloana „Țintă”: semnalele PROPOSAL / ALL_GOOD și agentul Legătură.

Doar tabele NOI (`create_all` nu adaugă coloane la tabelele existente): modulul se importă o singură
dată, la finalul `app/db.py`, ca `create_all` și `seed --reset` să le vadă.

- `signal_details`: câmpurile din lista închisă a semnalelor noi care nu au coloană în `signals`
  (`kind`, `period_days`, `messages_checked`, `warnings`, `help_requests`); un rând pe semnal, nimic altceva.
- `family_contacts`: când au interacționat ultima dată doi membri, în ordine canonică
  (`member_a` < `member_b`); fără conținut, doar ora. Se actualizează doar la interacțiuni existente
  în zona familiei (cerere preluată, „Am vorbit”, „Am sunat”).
- `suggestions`: sugestiile Legăturii, văzute doar de omul însuși (principiul 5).
"""

from __future__ import annotations

from datetime import datetime
from typing import Any

from sqlalchemy import CheckConstraint, ForeignKey, Index, Integer, String, text
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ENUM_LENGTH, ID_LENGTH, Base, utcnow


def _member(*, primary_key: bool = False, index: bool = False) -> Any:
    return mapped_column(
        String(ID_LENGTH),
        ForeignKey("members.id", ondelete="CASCADE"),
        primary_key=primary_key,
        index=index,
    )


class SignalDetail(Base):
    """Restul câmpurilor din SIGNAL_FIELDS pentru PROPOSAL și ALL_GOOD (doar valori din catalog și numere)."""

    __tablename__ = "signal_details"

    signal_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("signals.signal_id", ondelete="CASCADE"), primary_key=True
    )
    kind: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))
    period_days: Mapped[int | None] = mapped_column(Integer)
    messages_checked: Mapped[int | None] = mapped_column(Integer)
    warnings: Mapped[int | None] = mapped_column(Integer)
    help_requests: Mapped[int | None] = mapped_column(Integer)


class FamilyContact(Base):
    __tablename__ = "family_contacts"
    __table_args__ = (CheckConstraint("member_a < member_b", name="ck_family_contacts_canonical"),)

    member_a: Mapped[str] = _member(primary_key=True)
    member_b: Mapped[str] = _member(primary_key=True)
    last_at: Mapped[datetime] = mapped_column(default=utcnow)


class Suggestion(Base):
    __tablename__ = "suggestions"
    # Cel mult o sugestie deschisă pe om (două cereri simultane nu creează două).
    __table_args__ = (
        Index(
            "uq_suggestions_open_member",
            "member_id",
            unique=True,
            postgresql_where=text("state = 'OPEN'"),
        ),
    )

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    member_id: Mapped[str] = _member(index=True)
    candidate_id: Mapped[str] = _member()
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    closed_at: Mapped[datetime | None]
