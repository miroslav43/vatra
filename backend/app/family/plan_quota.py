"""Limita de propuneri noi pe zi (UTC): anti-spam pentru planul comun.

Fără limită, cineva ar putea propune și retrage la nesfârșit. Propunerile refuzate sau retrase se
șterg (testul 11), deci se numără separat, în `plan_proposal_quota`: doar câte propuneri a FĂCUT
cel care propune, pe partener și pe zi, nu ce s-a întâmplat cu ele. Zilele trecute se șterg la
următoarea propunere. Se cheamă sub blocarea rândului Member al celui care propune (vezi plans.py).
"""

from __future__ import annotations

from datetime import date, datetime, timezone

from sqlalchemy import delete, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts_plans import MAX_PROPOSALS_PER_DAY, MAX_PROPOSALS_PER_PARTNER_PER_DAY
from app.db_plans import PlanProposalQuota
from app.family import errors

_DAY_LIMIT = f"Ai trimis azi {MAX_PROPOSALS_PER_DAY} propuneri de plan. Mai poți propune mâine."
_PARTNER_LIMIT = "Ai trimis azi destule propuneri acestui om. Mai poți propune mâine."


def _day(now: datetime) -> date:
    return now.astimezone(timezone.utc).date()


def check_quota(db: Session, proposer_id: str, partner_id: str, now: datetime) -> None:
    """429 dacă omul a atins azi limita, în total sau către acest partener."""
    rows = db.execute(
        select(PlanProposalQuota.partner_id, PlanProposalQuota.count).where(
            PlanProposalQuota.member_id == proposer_id, PlanProposalQuota.day == _day(now)
        )
    )
    counts = {row.partner_id: row.count for row in rows}
    if sum(counts.values()) >= MAX_PROPOSALS_PER_DAY:
        raise errors.too_many(_DAY_LIMIT)
    if counts.get(partner_id, 0) >= MAX_PROPOSALS_PER_PARTNER_PER_DAY:
        raise errors.too_many(_PARTNER_LIMIT)


def record_proposal(db: Session, proposer_id: str, partner_id: str, now: datetime) -> None:
    """Numără o propunere reușită; zilele trecute ale aceluiași om se șterg."""
    today = _day(now)
    db.execute(
        delete(PlanProposalQuota).where(PlanProposalQuota.member_id == proposer_id, PlanProposalQuota.day < today)
    )
    statement = insert(PlanProposalQuota).values(member_id=proposer_id, partner_id=partner_id, day=today, count=1)
    db.execute(
        statement.on_conflict_do_update(
            index_elements=[PlanProposalQuota.member_id, PlanProposalQuota.partner_id, PlanProposalQuota.day],
            set_={"count": PlanProposalQuota.count + 1},
        )
    )
