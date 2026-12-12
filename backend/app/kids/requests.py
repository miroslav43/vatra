"""„Cer voie”, partea tutorelui: cererile deschise și răspunsul.

Răspunsul se salvează ca decizie: „Da” permite ținta (sau tot canalul), „Nu” o blochează, iar tutorele o
poate schimba oricând din listă. Dacă doi tutori răspund deodată, rămâne primul răspuns.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import delete, select
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, KidRequestOut, KidRequestState, RequestAnswer, TargetKind
from app.db_kids import KidApproval, KidRequest
from app.family import errors
from app.kids import approvals, youtube
from app.kids.access import KidAccess
from app.kids.agent import ledger

log = logging.getLogger(__name__)

_NOT_FOUND = "Nu am găsit această cerere."
_ANSWERED = "Cererea a primit deja un răspuns."
_NO_CHANNEL = "Nu am putut afla canalul acestui video. Poți aproba doar video-ul."


def list_open(db: Session, kid_id: str, now: datetime) -> list[KidRequestOut]:
    """Cererile fără răspuns, cele mai vechi întâi; la un video, și canalul lui."""
    rows = list(
        db.scalars(
            select(KidRequest)
            .where(KidRequest.kid_id == kid_id, KidRequest.state == KidRequestState.OPEN.value)
            .order_by(KidRequest.created_at, KidRequest.id)
        )
    )
    items = youtube.items_out(db, [(TargetKind(row.kind), row.target) for row in rows], now, kid_id)
    channel_ids = {
        item.channel_id for (kind, _), item in items.items() if kind is TargetKind.VIDEO and item.channel_id
    }
    channels = youtube.items_out(db, [(TargetKind.CHANNEL, channel_id) for channel_id in channel_ids], now)
    result: list[KidRequestOut] = []
    for row in rows:
        kind = TargetKind(row.kind)
        item = items[kind, row.target]
        channel = None
        if kind is TargetKind.VIDEO and item.channel_id:
            channel = channels[TargetKind.CHANNEL, item.channel_id]
        result.append(
            KidRequestOut(
                id=row.id,
                item=item,
                channel=channel,
                state=KidRequestState(row.state),
                created_at=row.created_at,
            )
        )
    return result


def answer(db: Session, access: KidAccess, request_id: str, body: RequestAnswer, now: datetime) -> None:
    """404 cerere necunoscută, 409 dacă are deja răspuns sau nu știm canalul cerut."""
    request = db.get(KidRequest, request_id)
    if request is None or request.kid_id != access.kid.id:
        raise errors.not_found(_NOT_FOUND)
    if request.state != KidRequestState.OPEN.value:
        raise errors.conflict(_ANSWERED)
    kind = TargetKind(request.kind)
    decision = Decision.ALLOW if body.approve else Decision.DENY
    if body.approve and body.whole_channel and kind is TargetKind.VIDEO:
        _allow_channel(db, access, request.target, body, now)
    else:
        approvals.save(db, access, kind, request.target, decision, body.topic if body.approve else None, now)
    if not approvals.close_open(db, access, kind, request.target, decision, now):
        raise errors.conflict(_ANSWERED)   # alt tutore a răspuns între timp: decizia de mai sus se anulează
    log.info("kids.request_answered request_id=%s kid_id=%s by=%s", request.id, access.kid.id, access.caller.id)


def _allow_channel(db: Session, access: KidAccess, video_id: str, body: RequestAnswer, now: datetime) -> None:
    target = (TargetKind.VIDEO, video_id)
    channel_id = youtube.items_out(db, [target], now)[target].channel_id
    if channel_id is None:
        raise errors.conflict(_NO_CHANNEL)
    approvals.save(db, access, TargetKind.CHANNEL, channel_id, Decision.ALLOW, body.topic, now)
    # un „Nu” mai vechi pe video ar bate canalul tocmai aprobat
    db.execute(
        delete(KidApproval).where(
            KidApproval.kid_id == access.kid.id,
            KidApproval.kind == TargetKind.VIDEO.value,
            KidApproval.target == video_id,
            KidApproval.decision == Decision.DENY.value,
        )
    )
    ledger.human_decided(db, access.kid.id, TargetKind.VIDEO, video_id, access.caller.id, now)
