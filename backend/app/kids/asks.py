"""„Cer voie”, partea copilului: o cerere pe țintă. Răspunde pe loc agentul, dacă e clar, altfel un tutore."""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime

from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, KidRequestCreate, KidRequestOut, KidRequestState, TargetKind
from app.db import new_id
from app.db_kids import KidRequest, KidSettings
from app.family import errors
from app.kids import youtube
from app.kids.access import KidAccess, require_notice, still_open
from app.kids.agent import act
from app.kids.agent.facts import asks_for_help
from app.kids.agent.judge import Verdict
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.asks")

MAX_OPEN = 20
_OPEN = KidRequestState.OPEN.value
_CLOSED = "Zona copilului s-a schimbat între timp. Încearcă din nou."
# Ca la răspunsul la profil: un titlu sau un site de ajutor nu ajunge la tutore, fiindcă el poate fi agresorul.
_HELP = (
    "Cererea asta nu am trimis-o nimănui. Dacă treci prin ceva greu sau cineva îți face rău, și de acasă, poți suna "
    "gratuit la 116 111, Telefonul Copilului. Dacă e urgent, la 112."
)
_TOO_MANY = "Ai deja multe cereri trimise. Așteaptă întâi un răspuns de la părinți."


@dataclass(frozen=True)
class Asked:
    """`answer_text`: textul pentru copil, doar când agentul a răspuns pe loc."""

    request: KidRequest
    answer_text: str | None = None


def ask(db: Session, access: KidAccess, body: KidRequestCreate, now: datetime) -> Asked:
    """A doua cerere pe aceeași țintă o întoarce pe prima, fără altă notificare. 429 la peste 20 deschise.

    Face commit înainte de agent: cererea rămâne a părintelui dacă agentul nu hotărăște sau nu mai apucă.
    """
    require_notice(access)
    kind, target = body.kind, youtube.normalize_target(body.kind, body.target)
    if asks_for_help(db, kind, target, now):
        raise errors.invalid(_HELP)
    request, created = _open(db, access.kid.id, kind, target, now)
    if not created:
        return Asked(request)
    db.commit()
    result = act.answer_request(db, access, request, now)
    if result.verdict is Verdict.HELP:
        db.execute(delete(KidRequest).where(KidRequest.id == request.id, KidRequest.state == _OPEN))
        db.commit()
        raise errors.invalid(_HELP)
    if result.verdict in (Verdict.ALLOW, Verdict.DENY):
        db.commit()
        return Asked(request, act.answer_text(kind, Decision(result.verdict.value)))
    if not still_open(db, access):
        raise errors.conflict(_CLOSED)
    db.refresh(request)
    if request.state == _OPEN:      # altfel un tutore a răspuns cât gândea agentul
        notify_guardians(db, access.kid.id, KidPush.KID_REQUEST, now)
    return Asked(request)


def _open(db: Session, kid_id: str, kind: TargetKind, target: str, now: datetime) -> tuple[KidRequest, bool]:
    """Cererea deschisă pe țintă și dacă e nouă."""
    # Cererile aceluiași copil intră pe rând: numărul celor deschise și „doar una pe țintă” rămân exacte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    open_rows = (KidRequest.kid_id == kid_id, KidRequest.state == _OPEN)
    existing = db.scalar(
        select(KidRequest).where(*open_rows, KidRequest.kind == kind.value, KidRequest.target == target)
    )
    if existing is not None:
        return existing, False
    if (db.scalar(select(func.count()).select_from(KidRequest).where(*open_rows)) or 0) >= MAX_OPEN:
        raise errors.too_many(_TOO_MANY)
    request = KidRequest(
        id=new_id("krq"), kid_id=kid_id, kind=kind.value, target=target, state=_OPEN, created_at=now
    )
    db.add(request)
    db.flush()
    log.info("kids.request_created request_id=%s kid_id=%s", request.id, kid_id)
    return request, True


def request_out(db: Session, asked: Asked, now: datetime) -> KidRequestOut:
    request = asked.request
    key = (TargetKind(request.kind), request.target)
    item = youtube.items_out(db, [key], now)[key]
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
