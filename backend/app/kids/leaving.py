"""Un om iese din familie sau nu mai e „adult”: ce se întâmplă cu copiii cărora le e tutore. Fără commit."""

from __future__ import annotations

from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.db import Member
from app.db_kids import KidApproval, KidGuardian, KidRequest
from app.family import errors

_ONLY_GUARDIAN = (
    "Ești singurul tutore al unui copil. Adaugă întâi alt tutore sau scoate copilul, din „Copiii mei”."
)
_STILL_GUARDIAN = "Ești tutorele unui copil, deci rămâi „adult”. Iese întâi din tutori, din „Copiii mei”."


def refuse_if_guardian(db: Session, member: Member) -> None:
    """La trecerea pe „bunic”: un tutore e mereu adult."""
    if db.scalar(select(KidGuardian.kid_id).where(KidGuardian.guardian_id == member.id).limit(1)) is not None:
        raise errors.conflict(_STILL_GUARDIAN)


def release(db: Session, member: Member) -> None:
    """Înainte de ștergerea unui membru: niciun copil nu rămâne fără tutore și nicio decizie nu se pierde.

    Rândurile cu `decided_by` s-ar șterge odată cu omul, iar golite ar însemna „a hotărât agentul”, care le-ar
    putea schimba. Trec deci la alt tutore al copilului.
    """
    kid_ids = db.scalars(
        select(KidGuardian.kid_id).where(KidGuardian.guardian_id == member.id).order_by(KidGuardian.kid_id)
    ).all()
    for kid_id in kid_ids:       # blocați pe rând: doi tutori care ies deodată nu trec amândoi
        db.execute(select(Member.id).where(Member.id == kid_id).with_for_update(key_share=True))
        others = db.scalar(
            select(func.count())
            .select_from(KidGuardian)
            .where(KidGuardian.kid_id == kid_id, KidGuardian.guardian_id != member.id)
        )
        if not others:
            raise errors.conflict(_ONLY_GUARDIAN)
    for table, column in ((KidApproval, KidApproval.decided_by), (KidRequest, KidRequest.answered_by)):
        heir = (
            select(func.min(KidGuardian.guardian_id))
            .where(KidGuardian.kid_id == table.kid_id, KidGuardian.guardian_id != member.id)
            .scalar_subquery()
        )
        db.execute(
            update(table)
            .where(column == member.id)
            .values({column.key: heir})
            .execution_options(synchronize_session=False)
        )
