"""Cum vede un participant planurile lui: lista, întrebarea „a ajutat?” și răspunsurile.

Reguli de vizibilitate:
- un plan îl văd doar cei doi participanți; restul familiei nu află nimic;
- `question_due` e true pentru mine la `accepted_at + PLAN_QUESTION_DAYS`, cât planul e ACTIVE și
  cât nu am răspuns; se pune o singură dată (după răspuns, inclusiv „Sar peste”, nu mai revine);
- `HELPED` și `NOT_REALLY` le văd ambii; `SKIPPED` nu se întoarce nimănui, nici celui care a sărit,
  deci din răspuns nu se poate deduce dacă celălalt a sărit sau încă nu a fost întrebat.
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from datetime import datetime, timedelta

from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.config_plans import PLAN_QUESTION_DAYS
from app.contracts import PersonRef, PlanAnswer, PlanKind, PlanState
from app.contracts_plans import ENDED_PLANS_VISIBLE_DAYS, MAX_ENDED_PLANS_LISTED, PlanOut
from app.db import Member
from app.db_plans import Plan, PlanAnswerRecord
from app.family.helpers import member_names

_VISIBLE_ANSWERS = frozenset({PlanAnswer.HELPED.value, PlanAnswer.NOT_REALLY.value})
_UNKNOWN_NAME = "Cineva din familie"


def question_time(plan: Plan) -> datetime | None:
    """Momentul de la care vine întrebarea, sau None pentru un plan care nu a pornit."""
    if plan.accepted_at is None:
        return None
    return plan.accepted_at + timedelta(days=PLAN_QUESTION_DAYS)


def is_question_open(plan: Plan, now: datetime) -> bool:
    """Planul e ACTIVE și a venit vremea întrebării (fără să țină cont de răspunsuri)."""
    due_at = question_time(plan)
    return plan.state == PlanState.ACTIVE.value and due_at is not None and now >= due_at


def other_participant(plan: Plan, member_id: str) -> str:
    return plan.partner_id if plan.proposer_id == member_id else plan.proposer_id


def list_plans(db: Session, member: Member, now: datetime) -> list[PlanOut]:
    """Planurile mele: întâi toate cele deschise (propuse de mine, primite, active), apoi istoricul.

    Cele deschise nu au tăietură: sunt mărginite de regulile „5 active pe om”, „unul nefinalizat pe
    pereche și tip” și de limita de propuneri pe zi. Doar istoricul ENDED (ultimele 30 de zile) are
    o limită, ca să nu poată împinge afară un plan deschis.
    """
    mine = or_(Plan.proposer_id == member.id, Plan.partner_id == member.id)
    open_plans = tuple(
        db.scalars(
            select(Plan)
            .where(mine, Plan.state != PlanState.ENDED.value)
            .order_by(Plan.created_at.desc(), Plan.id)
        )
    )
    cutoff = now - timedelta(days=ENDED_PLANS_VISIBLE_DAYS)
    ended_plans = tuple(
        db.scalars(
            select(Plan)
            .where(mine, Plan.state == PlanState.ENDED.value, Plan.ended_at >= cutoff)
            .order_by(Plan.ended_at.desc(), Plan.id)
            .limit(MAX_ENDED_PLANS_LISTED)
        )
    )
    return plans_out(db, (*open_plans, *ended_plans), member.id, now)


def plans_out(db: Session, plans: Iterable[Plan], member_id: str, now: datetime) -> list[PlanOut]:
    ordered = tuple(plans)
    if not ordered:
        return []
    names = member_names(db, (other_participant(plan, member_id) for plan in ordered))
    answers = _answers_by_plan(db, (plan.id for plan in ordered))
    return [_plan_out(plan, member_id, names, answers.get(plan.id, {}), now) for plan in ordered]


def plan_out(db: Session, plan: Plan, member_id: str, now: datetime) -> PlanOut:
    return plans_out(db, (plan,), member_id, now)[0]


def _answers_by_plan(db: Session, plan_ids: Iterable[str]) -> dict[str, dict[str, str]]:
    ids = tuple(plan_ids)
    rows = db.execute(
        select(PlanAnswerRecord.plan_id, PlanAnswerRecord.member_id, PlanAnswerRecord.answer).where(
            PlanAnswerRecord.plan_id.in_(ids)
        )
    )
    answers: dict[str, dict[str, str]] = {}
    for row in rows:
        answers[row.plan_id] = {**answers.get(row.plan_id, {}), row.member_id: row.answer}
    return answers


def _visible(answer: str | None) -> PlanAnswer | None:
    return PlanAnswer(answer) if answer in _VISIBLE_ANSWERS else None


def _plan_out(
    plan: Plan,
    member_id: str,
    names: Mapping[str, str],
    answers: Mapping[str, str],
    now: datetime,
) -> PlanOut:
    other_id = other_participant(plan, member_id)
    ended = plan.state == PlanState.ENDED.value
    return PlanOut(
        id=plan.id,
        kind=PlanKind(plan.kind),
        state=PlanState(plan.state),
        proposed_by_me=plan.proposer_id == member_id,
        partner=PersonRef(id=other_id, display_name=names.get(other_id, _UNKNOWN_NAME)),
        created_at=plan.created_at,
        accepted_at=plan.accepted_at,
        ended_at=plan.ended_at,
        ended_by_me=(plan.ended_by == member_id) if ended else None,
        question_due=is_question_open(plan, now) and member_id not in answers,
        my_answer=_visible(answers.get(member_id)),
        partner_answer=_visible(answers.get(other_id)),
    )
