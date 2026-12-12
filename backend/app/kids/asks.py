"""„Cer voie”, partea copilului: o cerere pe țintă, până răspunde un tutore."""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts_kids import KidRequestCreate, KidRequestOut, KidRequestState, TargetKind
from app.db import new_id
from app.db_kids import KidRequest, KidSettings
from app.family import errors
from app.kids import youtube
from app.kids.access import KidAccess, require_notice
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.asks")

MAX_OPEN = 20
_TOO_MANY = "Ai deja multe cereri trimise. Așteaptă întâi un răspuns de la părinți."


def ask(db: Session, access: KidAccess, body: KidRequestCreate, now: datetime) -> KidRequest:
    """A doua cerere pe aceeași țintă o întoarce pe prima, fără altă notificare. 429 la peste 20 deschise."""
    require_notice(access)
    target = youtube.normalize_target(body.kind, body.target)
    kid_id = access.kid.id
    # Cererile aceluiași copil intră pe rând: numărul celor deschise și „doar una pe țintă” rămân exacte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    open_rows = (KidRequest.kid_id == kid_id, KidRequest.state == KidRequestState.OPEN.value)
    existing = db.scalar(
        select(KidRequest).where(*open_rows, KidRequest.kind == body.kind.value, KidRequest.target == target)
    )
    if existing is not None:
        return existing
    if (db.scalar(select(func.count()).select_from(KidRequest).where(*open_rows)) or 0) >= MAX_OPEN:
        raise errors.too_many(_TOO_MANY)
    request = KidRequest(
        id=new_id("krq"),
        kid_id=kid_id,
        kind=body.kind.value,
        target=target,
        state=KidRequestState.OPEN.value,
        created_at=now,
    )
    db.add(request)
    db.flush()
    notify_guardians(db, kid_id, KidPush.KID_REQUEST, now)
    log.info("kids.request_created request_id=%s kid_id=%s", request.id, kid_id)
    return request


def request_out(db: Session, request: KidRequest, now: datetime) -> KidRequestOut:
    key = (TargetKind(request.kind), request.target)
    item = youtube.items_out(db, [key], now)[key]
    channel = None
    if key[0] is TargetKind.VIDEO and item.channel_id:
        channel_key = (TargetKind.CHANNEL, item.channel_id)
        channel = youtube.items_out(db, [channel_key], now)[channel_key]
    return KidRequestOut(
        id=request.id, item=item, channel=channel, state=KidRequestState(request.state), created_at=request.created_at
    )
