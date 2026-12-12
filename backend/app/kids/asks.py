"""„Cer voie”, partea copilului: o cerere pe țintă. Răspunde pe loc agentul, dacă e clar, altfel un tutore."""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, KidRequestCreate, KidRequestOut, KidRequestState, TargetKind
from app.db import new_id
from app.db_kids import KidApproval, KidRequest, KidSettings
from app.family import errors
from app.kids import help_targets, youtube
from app.kids.access import KidAccess, require_notice, still_open
from app.kids.agent import act
from app.kids.agent.facts import asks_for_help
from app.kids.agent.judge import Verdict
from app.kids.phone import apps
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.asks")

MAX_OPEN = 20
ASK_AGAIN_AFTER = timedelta(hours=24)   # după un „nu” al părintelui, aceeași cerere nu îl mai sună o zi
_OPEN = KidRequestState.OPEN.value
_CLOSED = "Zona copilului s-a schimbat între timp. Încearcă din nou."
# Ca la răspunsul la profil: un titlu sau un site de ajutor nu ajunge la tutore, fiindcă el poate fi agresorul.
_HELP = (
    "Cererea asta nu am trimis-o nimănui. Dacă treci prin ceva greu sau cineva îți face rău, și de acasă, poți suna "
    "gratuit la 116 111, Telefonul Copilului. Dacă e urgent, la 112."
)
_ALREADY_NO = "Un părinte a spus deja „nu” la asta. Dacă e important, vorbește cu el."
_TOO_MANY = "Ai deja multe cereri trimise. Așteaptă întâi un răspuns de la părinți."


@dataclass(frozen=True)
class Asked:
    """`answer_text`: textul pentru copil, doar când agentul a răspuns pe loc."""

    request: KidRequest
    answer_text: str | None = None


def ask(db: Session, access: KidAccess, body: KidRequestCreate, now: datetime) -> Asked:
    """A doua cerere pe aceeași țintă o întoarce pe prima, fără altă notificare. 429 la peste 20 deschise.

    Agentul se gândește înainte ca cererea să fie scrisă: dacă e un strigăt de ajutor, niciun tutore nu apucă s-o vadă.
    """
    require_notice(access)
    kid_id, kind, target = access.kid.id, body.kind, youtube.normalize_target(body.kind, body.target)
    helps, keys = asks_for_help(db, kid_id, kind, target, now)
    if helps:
        raise errors.invalid(_HELP)
    if (waiting := _waiting(db, kid_id, kind, target)) is not None:
        return Asked(waiting)
    if (refused := _refused_by_guardian(db, kid_id, kind, target, now)) is not None:
        return Asked(refused, _ALREADY_NO)
    judged = act.consider(db, access, kind, target, now)
    if judged is not None and judged.verdict is Verdict.HELP:
        db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
        help_targets.remember(db, kid_id, kind, target, now.date())
        db.commit()
        raise errors.invalid(_HELP)
    if not still_open(db, access):
        raise errors.conflict(_CLOSED)
    # Cererile aceluiași copil intră pe rând: numărul celor deschise și „doar una pe țintă” rămân exacte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    if judged is not None and judged.channel_id:
        keys.add((TargetKind.CHANNEL, judged.channel_id))
    if help_targets.known(db, kid_id, keys) or (kind is TargetKind.APP and apps.is_private(db, kid_id, target)):
        raise errors.invalid(_HELP)      # aceeași cerere, trimisă de două ori: cealaltă a fost recunoscută
    if (waiting := _waiting(db, kid_id, kind, target)) is not None:
        return Asked(waiting)
    request = KidRequest(id=new_id("krq"), kid_id=kid_id, kind=kind.value, target=target, state=_OPEN, created_at=now)
    db.add(request)
    db.flush()
    decision = act.settle(db, request, judged, now)
    if decision is not None:
        return Asked(request, act.answer_text(kind, decision))
    log.info("kids.request_created request_id=%s kid_id=%s", request.id, kid_id)
    notify_guardians(db, kid_id, KidPush.KID_REQUEST, now)
    return Asked(request)


def _refused_by_guardian(
    db: Session, kid_id: str, kind: TargetKind, target: str, now: datetime
) -> KidRequest | None:
    """Cererea la care un tutore a spus „nu” de curând, dacă ținta e încă oprită de un om."""
    still_denied = (
        select(KidApproval.id)
        .where(
            KidApproval.kid_id == kid_id,
            KidApproval.kind == kind.value,
            KidApproval.target == target,
            KidApproval.decision == Decision.DENY.value,
            KidApproval.decided_by.is_not(None),
        )
        .exists()
    )
    return db.scalar(
        select(KidRequest)
        .where(
            KidRequest.kid_id == kid_id,
            KidRequest.kind == kind.value,
            KidRequest.target == target,
            KidRequest.state == KidRequestState.DENIED.value,
            KidRequest.answered_by.is_not(None),
            KidRequest.answered_at > now - ASK_AGAIN_AFTER,
            still_denied,
        )
        .order_by(KidRequest.answered_at.desc())
        .limit(1)
    )


def _waiting(db: Session, kid_id: str, kind: TargetKind, target: str) -> KidRequest | None:
    """Cererea deschisă pe țintă. 429 dacă sunt deja prea multe altele."""
    open_rows = (KidRequest.kid_id == kid_id, KidRequest.state == _OPEN)
    existing = db.scalar(
        select(KidRequest).where(*open_rows, KidRequest.kind == kind.value, KidRequest.target == target)
    )
    if existing is None:
        count = db.scalar(select(func.count()).select_from(KidRequest).where(*open_rows)) or 0
        if count >= MAX_OPEN:
            raise errors.too_many(_TOO_MANY)
    return existing


def request_out(db: Session, asked: Asked, now: datetime) -> KidRequestOut:
    request = asked.request
    key = (TargetKind(request.kind), request.target)
    item = youtube.items_out(db, [key], now, request.kid_id)[key]
    channel = None
    if key[0] is TargetKind.VIDEO and item.channel_id:
        channel_key = (TargetKind.CHANNEL, item.channel_id)
        channel = youtube.items_out(db, [channel_key], now)[channel_key]
    return KidRequestOut(
        id=request.id,
        item=item,
        channel=channel,
        state=KidRequestState(request.state),
        created_at=request.created_at,
        answer_text=asked.answer_text,
    )
