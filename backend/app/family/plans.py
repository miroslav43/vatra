"""Comenzile planului comun: propun, accept, „Nu acum”, închei, răspund la „A ajutat?”.

Fiecare acțiune e făcută direct și vizibil de unul dintre cei doi participanți; nu e un semnal
despre cineva trimis automat, deci nu trece prin poartă și nu intră în jurnal. Fără notificări push
(principiul 9): propunerea și întrebarea apar doar când omul deschide aplicația.

Testul 11: „Nu acum” ȘTERGE propunerea; nu rămâne nicio stare de „refuzat”, iar cel care a propus
doar nu o mai vede. La fel `end` pe o propunere (retragere sau refuz): rândul se șterge, deci
ENDED există doar pentru planurile care au fost ACTIVE. Logurile au doar id-uri și tipul planului
(nici răspunsul, nici cine a șters o propunere). Propunerile noi au o limită pe zi (`plan_quota`).

Erorile sunt `FamilyError` (403/404/409/422/429) cu mesaje în română. Funcțiile nu fac commit.
Blocări: Member (FOR NO KEY UPDATE, în ordinea id-urilor) → plans → plan_answers.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from datetime import datetime

from sqlalchemy import and_, func, or_, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.config_plans import PLAN_QUESTION_DAYS
from app.contracts import PlanAnswer, PlanKind, PlanState
from app.contracts_plans import MAX_ACTIVE_PLANS, PlanCreate
from app.db import ID_LENGTH, Member, new_id
from app.db_plans import Plan, PlanAnswerRecord
from app.family import errors
from app.family.plan_quota import check_quota, record_proposal
from app.family.plans_view import is_question_open

log = logging.getLogger(__name__)

_SELF = "Un plan se face în doi. Alege pe altcineva din familie."
_NOT_IN_FAMILY = "Nu am găsit acest om în familia ta."
_SHIELD_NEEDS_MINOR = "Planul despre scut se face cu un copil care are scutul pornit pe telefon."
_TOO_MANY_TO_PROPOSE = f"Ai deja {MAX_ACTIVE_PLANS} planuri active. Încheie unul înainte să propui altul."
_TOO_MANY_TO_ACCEPT = f"Ai deja {MAX_ACTIVE_PLANS} planuri active. Încheie unul ca să-l poți accepta pe acesta."
_PARTNER_FULL = f"Planul nu poate porni acum: celălalt om are deja {MAX_ACTIVE_PLANS} planuri active."
_DUPLICATE = "Aveți deja acest plan, propus sau pornit."
_NOT_FOUND = "Nu am găsit acest plan."
_ONLY_PARTNER_ACCEPTS = "Planul l-ai propus tu: îl poate accepta doar celălalt om."
_ONLY_PARTNER_DECLINES = "Propunerea ta o poți retrage cu „Retrage propunerea”."
_NOT_WAITING = "Planul nu mai așteaptă un răspuns."
_ALREADY_ENDED = "Planul s-a încheiat deja."
_NOT_ACTIVE = "Întrebarea se pune doar pentru un plan pornit."
_ALREADY_ANSWERED = "Ai răspuns deja. Întrebarea se pune o singură dată."


def propose(db: Session, member: Member, body: PlanCreate, now: datetime) -> Plan:
    """Plan nou, PROPOSED, de la `member` către un om din familia lui."""
    if body.partner_id == member.id:
        raise errors.invalid(_SELF)
    partner = db.scalar(
        select(Member).where(Member.id == body.partner_id, Member.family_id == member.family_id)
    )
    if partner is None:
        raise errors.not_found(_NOT_IN_FAMILY)
    if body.kind is PlanKind.SHIELD_TALK and not (member.is_minor or partner.is_minor):
        raise errors.invalid(_SHIELD_NEEDS_MINOR)
    _lock_members(db, (member.id,))
    if _active_count(db, member.id) >= MAX_ACTIVE_PLANS:
        raise errors.conflict(_TOO_MANY_TO_PROPOSE)
    if _open_plan_exists(db, member.id, partner.id, body.kind):
        raise errors.conflict(_DUPLICATE)
    check_quota(db, member.id, partner.id, now)
    plan = Plan(
        id=new_id("pln"),
        family_id=member.family_id,
        proposer_id=member.id,
        partner_id=partner.id,
        kind=body.kind.value,
        state=PlanState.PROPOSED.value,
        created_at=now,
    )
    try:
        with db.begin_nested():  # indexul unic prinde și două propuneri trimise deodată
            db.add(plan)
            db.flush()
    except IntegrityError:
        raise errors.conflict(_DUPLICATE) from None
    record_proposal(db, member.id, partner.id, now)
    log.info(
        "plans.proposed plan_id=%s kind=%s proposer_id=%s partner_id=%s",
        plan.id, plan.kind, plan.proposer_id, plan.partner_id,
    )
    return plan


def accept(db: Session, member: Member, plan_id: str, now: datetime) -> Plan:
    """Doar partenerul, doar din PROPOSED; un plan deja pornit se întoarce neschimbat."""
    found = _participant_plan(db, member, plan_id)
    if found.partner_id != member.id:
        raise errors.forbidden(_ONLY_PARTNER_ACCEPTS)
    _lock_members(db, (found.proposer_id, found.partner_id))
    plan = _participant_plan(db, member, plan_id, lock=True)
    if plan.state == PlanState.ACTIVE.value:
        return plan
    if plan.state != PlanState.PROPOSED.value:
        raise errors.conflict(_ALREADY_ENDED)
    if _active_count(db, member.id) >= MAX_ACTIVE_PLANS:
        raise errors.conflict(_TOO_MANY_TO_ACCEPT)
    if _active_count(db, plan.proposer_id) >= MAX_ACTIVE_PLANS:
        raise errors.conflict(_PARTNER_FULL)
    plan.state = PlanState.ACTIVE.value
    plan.accepted_at = now
    db.flush()
    log.info("plans.accepted plan_id=%s kind=%s", plan.id, plan.kind)
    return plan


def decline(db: Session, member: Member, plan_id: str) -> None:
    """„Nu acum”: doar partenerul, doar din PROPOSED. Șterge rândul: fără stare, fără urmă."""
    plan = _participant_plan(db, member, plan_id, lock=True)
    if plan.partner_id != member.id:
        raise errors.forbidden(_ONLY_PARTNER_DECLINES)
    if plan.state != PlanState.PROPOSED.value:
        raise errors.conflict(_NOT_WAITING)
    _remove_proposal(db, plan)


def end(db: Session, member: Member, plan_id: str, now: datetime) -> None:
    """Oricare participant: un plan ACTIVE devine ENDED; o propunere se ȘTERGE.

    Pe o propunere, `end` e retragerea (de la cel care a propus) sau refuzul (de la partener); în
    ambele cazuri rândul dispare, ca la „Nu acum”, fără nicio stare și fără nicio urmă (testul 11).
    """
    plan = _participant_plan(db, member, plan_id, lock=True)
    if plan.state == PlanState.ENDED.value:
        return
    if plan.state == PlanState.PROPOSED.value:
        _remove_proposal(db, plan)
        return
    plan.state = PlanState.ENDED.value
    plan.ended_at = now
    plan.ended_by = member.id
    db.flush()
    log.info("plans.ended plan_id=%s kind=%s ended_by=%s", plan.id, plan.kind, member.id)


def answer(db: Session, member: Member, plan_id: str, value: PlanAnswer, now: datetime) -> Plan:
    """Răspunsul la „A ajutat planul?”: doar pe un plan ACTIVE, după ce a venit întrebarea, o dată."""
    plan = _participant_plan(db, member, plan_id, lock=True)
    if plan.state != PlanState.ACTIVE.value:
        raise errors.conflict(_NOT_ACTIVE)
    if not is_question_open(plan, now):
        raise errors.conflict(f"Întrebarea vine la {PLAN_QUESTION_DAYS} zile după ce a pornit planul.")
    inserted = db.scalar(
        insert(PlanAnswerRecord)
        .values(plan_id=plan.id, member_id=member.id, answer=value.value, answered_at=now)
        .on_conflict_do_nothing(index_elements=[PlanAnswerRecord.plan_id, PlanAnswerRecord.member_id])
        .returning(PlanAnswerRecord.plan_id)
    )
    if inserted is None:
        raise errors.conflict(_ALREADY_ANSWERED)
    # fără răspuns în log: „Sar peste” nu lasă nicio urmă deosebită
    log.info("plans.answered plan_id=%s kind=%s", plan.id, plan.kind)
    return plan


# ------------------------------------------------------------------ ajutoare


def _remove_proposal(db: Session, plan: Plan) -> None:
    """Șterge o propunere (refuzată sau retrasă). Logul nu spune cine și nici de ce."""
    plan_id, kind = plan.id, plan.kind
    db.delete(plan)
    db.flush()
    log.info("plans.proposal_removed plan_id=%s kind=%s", plan_id, kind)


def _participant_plan(db: Session, member: Member, plan_id: str, *, lock: bool = False) -> Plan:
    """Planul, doar dacă `member` e unul dintre cei doi; altfel același 404 (nu spune că există)."""
    if not plan_id or len(plan_id) > ID_LENGTH:
        raise errors.not_found(_NOT_FOUND)
    statement = select(Plan).where(
        Plan.id == plan_id, or_(Plan.proposer_id == member.id, Plan.partner_id == member.id)
    )
    if lock:
        statement = statement.with_for_update().execution_options(populate_existing=True)
    plan = db.scalar(statement)
    if plan is None:
        raise errors.not_found(_NOT_FOUND)
    return plan


def _lock_members(db: Session, member_ids: Iterable[str]) -> None:
    """Serializează numărarea planurilor active ale acestor oameni (fără să blocheze cheile străine)."""
    ordered = sorted(set(member_ids))
    db.execute(
        select(Member.id).where(Member.id.in_(ordered)).order_by(Member.id).with_for_update(key_share=True)
    )


def _active_count(db: Session, member_id: str) -> int:
    return db.scalar(
        select(func.count())
        .select_from(Plan)
        .where(
            Plan.state == PlanState.ACTIVE.value,
            or_(Plan.proposer_id == member_id, Plan.partner_id == member_id),
        )
    ) or 0


def _open_plan_exists(db: Session, first_id: str, second_id: str, kind: PlanKind) -> bool:
    pair = or_(
        and_(Plan.proposer_id == first_id, Plan.partner_id == second_id),
        and_(Plan.proposer_id == second_id, Plan.partner_id == first_id),
    )
    found = db.scalar(
        select(Plan.id).where(pair, Plan.kind == kind.value, Plan.state != PlanState.ENDED.value).limit(1)
    )
    return found is not None
