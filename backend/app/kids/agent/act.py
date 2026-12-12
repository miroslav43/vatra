"""Răspunsul pe loc la „Cer voie” și scrierea oricărei decizii a agentului.

Ordinea pentru o cerere: e pornit agentul? a hotărât deja cineva aici? → modelul, fără tranzacție deschisă și fără ca
cererea să existe undeva → cererea, din nou verificările, decizia și jurnalul, toate deodată. Orice nu se potrivește
ajunge la părinte. Un refuz al agentului nu e ultimul cuvânt: a doua cerere ajunge la părinte.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_agent import AgentActionKind
from app.contracts_kids import Decision, KidRequestState, TargetKind
from app.db import new_id
from app.db_kids import KidApproval, KidRequest, KidSettings
from app.family import errors
from app.kids.access import KidAccess
from app.kids.agent import channels, context, ledger, settings
from app.kids.agent.facts import collect
from app.kids.agent.judge import Judgement, Verdict, judge

log = logging.getLogger("vatra.kids.agent")

MAX_ALLOWS_PER_DAY = 20
# Câte întrebări pune un copil modelului într-o oră.
_per_kid = SlidingWindowLimiter(limit=40, window_s=60 * 60)
_SLOW_DOWN = "Ai cerut multe într-un timp scurt. Mai încearcă peste puțin timp."

_NAMES = {
    TargetKind.VIDEO: "Video-ul",
    TargetKind.CHANNEL: "Canalul",
    TargetKind.SITE: "Site-ul",
    TargetKind.APP: "Aplicația",
}


def answer_text(kind: TargetKind, decision: Decision) -> str:
    """Pentru copil, din texte fixe: motivul adevărat ar spune ce a scris părintele despre el."""
    if decision is Decision.ALLOW:
        return f"Da! {_NAMES[kind]} se poate deschide acum."
    return f"{_NAMES[kind]} nu se potrivește acum. Dacă mai ceri o dată, întrebarea ajunge la părintele tău."


def consider(db: Session, access: KidAccess, kind: TargetKind, target: str, now: datetime) -> Judgement | None:
    """Partea lentă, înainte ca cererea să fie scrisă. None = agentul nu se bagă aici; HELP = nu ajunge la un tutore.

    Limita de aprobări pe zi nu se verifică aici: și a 21-a cerere poate fi un strigăt de ajutor. Din același motiv,
    peste 40 de întrebări pe oră copilul mai așteaptă (429), în loc să trimitem la tutore ceva necitit. O aplicație se
    cere doar după ce a oprit-o cineva, deci cererea ei e mereu pentru un tutore.
    """
    kid_id = access.kid.id
    if kind is TargetKind.APP or not _is_open(db, kid_id, kind, target):
        return None
    if _per_kid.blocked(kid_id):
        raise errors.too_many(_SLOW_DOWN)
    _per_kid.hit(kid_id)
    known = context.build(db, kid_id, access.settings.tier)
    db.commit()   # eliberează conexiunea cât răspund YouTube și modelul
    return judge(known, collect(db, kind, target, now)) if known is not None else None


def settle(db: Session, request: KidRequest, judged: Judgement | None, now: datetime) -> Decision | None:
    """Închide cererea abia scrisă, dacă agentul a hotărât. None = rămâne la părinte. Nu face commit."""
    if judged is None:
        return None
    kid_id, kind, target = request.kid_id, TargetKind(request.kind), request.target
    # La `consider` ținta era liberă, deci ce e acum aici s-a hotărât între timp: un om, sau aceeași cerere trimisă de două ori.
    decision = _decided(db, kid_id, kind, target)
    if decision is None:
        if judged.verdict not in (Verdict.ALLOW, Verdict.DENY) or not _is_open(db, kid_id, kind, target):
            return None
        if judged.verdict is Verdict.ALLOW and _allowed_today(db, kid_id, now) >= MAX_ALLOWS_PER_DAY:
            return None
        if not decide(db, kid_id, kind, target, judged, AgentActionKind(judged.verdict.value), now):
            return None
        decision = Decision(judged.verdict.value)
    request.state = (KidRequestState.APPROVED if decision is Decision.ALLOW else KidRequestState.DENIED).value
    request.answered_at = now
    log.info("kids.agent_answered request_id=%s kid_id=%s", request.id, kid_id)
    return decision


def decide(
    db: Session, kid_id: str, kind: TargetKind, target: str, judged: Judgement, action: AgentActionKind, now: datetime
) -> bool:
    """Scrie decizia și jurnalul. False dacă un om a hotărât deja, aici sau pe canalul video-ului: el nu se suprascrie."""
    # Deciziile pentru același copil intră pe rând: limita pe zi și canalele oprite rămân exacte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    decision = Decision(judged.verdict.value)
    if not ledger.is_free(db, kid_id, kind, target):
        return False
    if channels.against_human(db, kid_id, kind, target, decision, judged.channel_id):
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
    if kind is TargetKind.CHANNEL and decision is Decision.DENY:
        channels.close_videos(db, kid_id, target, now)
    old = before.new if before is not None else None
    # Canalul rămâne în jurnal: cache-ul YouTube se golește la 30 de zile, decizia omului nu.
    new = {"decision": decision.value, "channel_id": judged.channel_id}
    ledger.record(
        db, kid_id, action, judged.reason, now, target=(kind, target), old=old, new=new
    )
    return True


def _is_open(db: Session, kid_id: str, kind: TargetKind, target: str) -> bool:
    """Agent pornit și nicio decizie mai veche aici, nici a lui: a doua cerere e pentru părinte."""
    if settings.working(db, kid_id) is None:
        return False
    return ledger.is_free(db, kid_id, kind, target) and ledger.active_on(db, kid_id, kind, target) is None


def _allowed_today(db: Session, kid_id: str, now: datetime) -> int:
    return ledger.count_since(db, kid_id, AgentActionKind.ALLOW, now - timedelta(days=1))


def _decided(db: Session, kid_id: str, kind: TargetKind, target: str) -> Decision | None:
    found = db.scalar(
        select(KidApproval.decision).where(
            KidApproval.kid_id == kid_id, KidApproval.kind == kind.value, KidApproval.target == target
        )
    )
    return Decision(found) if found else None
