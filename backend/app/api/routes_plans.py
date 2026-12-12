"""Planul comun și întrebarea „a ajutat?”: `/v1/me/plans` (coloana „Țintă”).

Un plan e o înțelegere între doi membri ai aceleiași familii, dintr-un catalog fix. Îl văd doar
cei doi. Acțiunile sunt făcute direct de om, deci nu trec prin poartă și nu intră în jurnal; nu
pleacă nicio notificare (principiul 9). Regulile sunt în `family/plans.py` și `family/plans_view.py`.
"""

from __future__ import annotations

from collections.abc import Callable
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.api.auth import current_member
from app.contracts import OkResponse
from app.contracts_plans import PlanAnswerRequest, PlanCreate, PlanOut
from app.db import Member, get_db, utcnow
from app.family import plans
from app.family.errors import FamilyError
from app.family.plans_view import list_plans, plan_out

router = APIRouter(tags=["plans"])

T = TypeVar("T")


def _run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit; o eroare a regulilor devine HTTPException, cu rollback."""
    try:
        result = action()
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


@router.get("/me/plans", response_model=list[PlanOut])
def get_plans(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[PlanOut]:
    """Planurile mele: propuse de mine, primite, active, încheiate în ultimele 30 de zile."""
    return list_plans(db, member, utcnow())


@router.post("/me/plans", response_model=PlanOut, status_code=status.HTTP_201_CREATED)
def post_plan(
    body: PlanCreate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> PlanOut:
    """422 pentru mine însumi, 404 pentru altă familie, 409 dublură sau 5 active, 429 limita pe zi."""
    now = utcnow()
    plan = _run(db, lambda: plans.propose(db, member, body, now))
    return plan_out(db, plan, member.id, now)


@router.post("/me/plans/{plan_id}/accept", response_model=PlanOut)
def accept_plan(
    plan_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> PlanOut:
    now = utcnow()
    plan = _run(db, lambda: plans.accept(db, member, plan_id, now))
    return plan_out(db, plan, member.id, now)


@router.post("/me/plans/{plan_id}/decline", response_model=OkResponse)
def decline_plan(
    plan_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> OkResponse:
    """„Nu acum”: propunerea se șterge, fără nicio stare de „refuzat” (testul 11)."""
    _run(db, lambda: plans.decline(db, member, plan_id))
    return OkResponse()


@router.post("/me/plans/{plan_id}/end", response_model=OkResponse)
def end_plan(
    plan_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Un plan pornit devine ENDED pentru amândoi; o propunere (retrasă sau refuzată) se șterge."""
    now = utcnow()
    _run(db, lambda: plans.end(db, member, plan_id, now))
    return OkResponse()


@router.post("/me/plans/{plan_id}/answer", response_model=PlanOut)
def answer_plan(
    plan_id: str,
    body: PlanAnswerRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> PlanOut:
    now = utcnow()
    plan = _run(db, lambda: plans.answer(db, member, plan_id, body.answer, now))
    return plan_out(db, plan, member.id, now)
