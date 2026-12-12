"""Propunerile de treaptă salvate: cea deschisă și răspunsul tutorelui.

Treapta se schimbă la „Da” sau prin agent, sub treapta maximă aleasă de părinte (`agent/limits.py`); după un „Nu”,
agentul n-o mai schimbă. O propunere făcută pentru o treaptă care între timp s-a schimbat din setări nu se mai arată și
nu se mai poate accepta. Funcțiile nu fac commit.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_agent import AgentActionKind
from app.contracts_kids import TierAdviceOut
from app.db_kids import KidSettings, KidTierAdvice
from app.family import errors
from app.kids.agent import ledger

log = logging.getLogger(__name__)

OPEN, ACCEPTED, DECLINED = "OPEN", "ACCEPTED", "DECLINED"

_NOT_FOUND = "Nu am găsit această propunere."
_NOT_OPEN = "La propunerea aceasta s-a răspuns deja."
_TIER_CHANGED = "Treapta s-a schimbat între timp, deci propunerea nu mai e valabilă."


def open_advice(db: Session, kid_id: str) -> TierAdviceOut | None:
    """Propunerea care așteaptă răspuns, dacă încă pornește de la treapta de acum."""
    row = db.scalar(
        select(KidTierAdvice)
        .join(KidSettings, KidSettings.kid_id == KidTierAdvice.kid_id)
        .where(
            KidTierAdvice.kid_id == kid_id,
            KidTierAdvice.state == OPEN,
            KidTierAdvice.from_tier == KidSettings.tier,
        )
        .order_by(KidTierAdvice.created_at.desc())
        .limit(1)
    )
    if row is None:
        return None
    return TierAdviceOut(
        id=row.id,
        from_tier=row.from_tier,
        to_tier=row.to_tier,
        reason=row.reason,
        created_at=row.created_at,
    )


def answer_advice(
    db: Session, kid_id: str, guardian_id: str, advice_id: str, accept: bool, now: datetime
) -> None:
    """404 dacă nu e a copilului, 409 dacă nu mai e OPEN sau dacă treapta s-a schimbat între timp."""
    settings = db.scalar(
        select(KidSettings)
        .where(KidSettings.kid_id == kid_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    row = db.scalar(
        select(KidTierAdvice)
        .where(KidTierAdvice.id == advice_id, KidTierAdvice.kid_id == kid_id)
        .with_for_update()
    )
    if settings is None or row is None:
        raise errors.not_found(_NOT_FOUND)
    if row.state != OPEN:
        raise errors.conflict(_NOT_OPEN)
    if accept:
        if settings.tier != row.from_tier:
            raise errors.conflict(_TIER_CHANGED)
        settings.tier = row.to_tier
        settings.updated_at = now
        ledger.replace_value(db, kid_id, AgentActionKind.TIER, guardian_id, now)
    else:
        ledger.tier_refused(db, kid_id, guardian_id, now)
    row.state = ACCEPTED if accept else DECLINED
    row.answered_at = now
    log.info("kids.tier_advice_answered kid_id=%s advice_id=%s accepted=%d", kid_id, advice_id, accept)
