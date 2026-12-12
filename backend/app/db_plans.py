"""Tabelele planului comun: `plans` și `plan_answers` (coloana „Țintă”).

Tabele noi, într-un modul separat: `create_all` le creează și pe o bază existentă (nu adaugă coloane
la tabelele vechi). `app/db.py` importă modulul la final, ca `create_all` și `seed --reset` să le vadă.

Un plan e o înțelegere între doi membri ai aceleiași familii, dintr-un catalog fix (`PlanKind`),
fără text liber. Nu e un semnal: nu trece prin poartă și nu intră în jurnal (vezi INTERFACES).
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import ForeignKey, Index, String, func
from sqlalchemy.orm import Mapped, mapped_column

from app.contracts import PlanState
from app.db import ENUM_LENGTH, ID_LENGTH, Base, _member_fk, utcnow


class Plan(Base):
    """Stări: PROPOSED → ACTIVE → ENDED. Un refuz („Nu acum”) șterge rândul, fără nicio stare."""

    __tablename__ = "plans"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    family_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("families.id", ondelete="CASCADE"), index=True
    )
    proposer_id: Mapped[str] = _member_fk()
    partner_id: Mapped[str] = _member_fk()
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH), default=PlanState.PROPOSED.value)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    accepted_at: Mapped[datetime | None]
    ended_at: Mapped[datetime | None]
    ended_by: Mapped[str | None] = _member_fk(nullable=True, index=False)


# Cel mult un plan nefinalizat pe pereche (în orice ordine) și tip: a doua propunere dă 409,
# chiar și când două cereri sosesc deodată.
Index(
    "uq_plans_open_pair_kind",
    func.least(Plan.proposer_id, Plan.partner_id),
    func.greatest(Plan.proposer_id, Plan.partner_id),
    Plan.kind,
    unique=True,
    postgresql_where=Plan.state != PlanState.ENDED.value,
)


class PlanAnswerRecord(Base):
    """Răspunsul unui participant la „A ajutat planul?”: unul singur pe plan și om."""

    __tablename__ = "plan_answers"

    plan_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("plans.id", ondelete="CASCADE"), primary_key=True
    )
    member_id: Mapped[str] = _member_fk(primary_key=True)
    answer: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    answered_at: Mapped[datetime] = mapped_column(default=utcnow)
