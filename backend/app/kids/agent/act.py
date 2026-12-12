"""Răspunsul pe loc la „Cer voie” și scrierea oricărei decizii a agentului.

Ordinea pentru o cerere: e pornit agentul? a hotărât deja cineva aici? → modelul, fără tranzacție deschisă → din nou
verificările, cu zona blocată → decizia, jurnalul și cererea închisă, toate deodată. Orice nu se potrivește rămâne
cererea de dinainte, la părinte. Un refuz al agentului nu e ultimul cuvânt: a doua cerere ajunge la părinte.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_agent import AgentActionKind
from app.contracts_kids import Decision, KidRequestState, TargetKind
from app.db import new_id
from app.db_kids import KidApproval, KidRequest, KidSettings
from app.kids.access import KidAccess, still_open
from app.kids.agent import context, ledger, settings
from app.kids.agent.facts import TargetFacts, collect
from app.kids.agent.judge import Judgement, Verdict, judge

log = logging.getLogger("vatra.kids.agent")

MAX_ALLOWS_PER_DAY = 20
# Câte întrebări pune un copil modelului într-o oră; peste, cererile ajung la părinte, ca înainte.
_per_kid = SlidingWindowLimiter(limit=40, window_s=60 * 60)

_NAMES = {TargetKind.VIDEO: "Video-ul", TargetKind.CHANNEL: "Canalul", TargetKind.SITE: "Site-ul"}


def answer_text(kind: TargetKind, decision: Decision) -> str:
    """Pentru copil, din texte fixe: motivul adevărat ar spune ce a scris părintele despre el."""
    if decision is Decision.ALLOW:
        return f"Da! {_NAMES[kind]} se poate deschide acum."
    return f"{_NAMES[kind]} nu se potrivește acum. Dacă mai ceri o dată, întrebarea ajunge la părintele tău."


def answer_request(db: Session, access: KidAccess, request: KidRequest, now: datetime) -> Judgement:
    """Judecă o cerere deja salvată. ASK = rămâne la părinte; HELP = nu are voie să ajungă la el."""
    kind, target, kid_id = TargetKind(request.kind), request.target, access.kid.id
    if not _may_decide(db, kid_id, kind, target, now) or _per_kid.blocked(kid_id):
        return Judgement(Verdict.ASK)
    _per_kid.hit(kid_id)
    known = context.build(db, kid_id, access.settings.tier)
    db.commit()   # eliberează conexiunea cât răspund YouTube și modelul
    if known is None:
        return Judgement(Verdict.ASK)
    facts = collect(db, kind, target, now)
    result = judge(known, facts)
    if result.verdict not in (Verdict.ALLOW, Verdict.DENY):
        return result
    decision = Decision(result.verdict.value)
    if not still_open(db, access):
        return Judgement(Verdict.ASK)
    # Deciziile agentului pentru același copil intră pe rând: limita pe zi rămâne exactă.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    if not _may_decide(db, kid_id, kind, target, now) or _channel_denied(db, kid_id, kind, facts, decision):
        return Judgement(Verdict.ASK)
    if not decide(db, kid_id, kind, target, decision, AgentActionKind(decision.value), result.reason, now):
        return Judgement(Verdict.ASK)
    closed = db.execute(
        update(KidRequest)
        .where(KidRequest.id == request.id, KidRequest.state == KidRequestState.OPEN.value)
        .values(
            state=(KidRequestState.APPROVED if decision is Decision.ALLOW else KidRequestState.DENIED).value,
            answered_at=now,
        )
    )
    if not closed.rowcount:      # un tutore a răspuns chiar acum: decizia de mai sus se anulează cu totul
        db.rollback()
        return Judgement(Verdict.ASK)
    log.info("kids.agent_answered request_id=%s kid_id=%s", request.id, kid_id)
    return result


def decide(
    db: Session,
    kid_id: str,
    kind: TargetKind,
    target: str,
    decision: Decision,
    action: AgentActionKind,
    reason: str,
    now: datetime,
) -> bool:
    """Scrie decizia și jurnalul. False dacă un om a hotărât deja: rândul lui nu se suprascrie niciodată."""
    if not ledger.is_free(db, kid_id, kind, target):
        return False
    before = ledger.active_on(db, kid_id, kind, target)
    changes = {"decision": decision.value, "topic": None, "updated_at": now}
    saved = db.scalar(
        insert(KidApproval)
        .values(id=new_id("kap"), kid_id=kid_id, kind=kind.value, target=target, decided_by=None, **changes)
        .on_conflict_do_update(
            constraint="uq_kid_approvals_target", set_=changes, where=KidApproval.decided_by.is_(None)
        )
        .returning(KidApproval.id)
    )
    if saved is None:
        return False
    old = before.new if before is not None else None
    ledger.record(
        db, kid_id, action, reason, now, target=(kind, target), old=old, new={"decision": decision.value}
    )
    return True


def _may_decide(db: Session, kid_id: str, kind: TargetKind, target: str, now: datetime) -> bool:
    """Pornit, sub limita pe zi și fără nicio decizie mai veche aici, nici a lui: a doua cerere e pentru părinte."""
    if settings.working(db, kid_id) is None:
        return False
    if not ledger.is_free(db, kid_id, kind, target) or ledger.active_on(db, kid_id, kind, target) is not None:
        return False
    since = now - timedelta(days=1)
    return ledger.count_since(db, kid_id, AgentActionKind.ALLOW, since) < MAX_ALLOWS_PER_DAY


def _channel_denied(db: Session, kid_id: str, kind: TargetKind, facts: TargetFacts, decision: Decision) -> bool:
    """Un video permis bate un canal oprit. Dacă cineva a oprit canalul (sau nu-l știm), hotărăște tot un părinte."""
    if kind is not TargetKind.VIDEO or decision is not Decision.ALLOW:
        return False
    denied = set(
        db.scalars(
            select(KidApproval.target).where(
                KidApproval.kid_id == kid_id,
                KidApproval.kind == TargetKind.CHANNEL.value,
                KidApproval.decision == Decision.DENY.value,
            )
        )
    )
    return bool(denied) and (facts.channel_id is None or facts.channel_id in denied)
