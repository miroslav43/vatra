"""Căutarea copilului pe YouTube: întâi pericolul, apoi istoricul, apoi rezultatele, cu „Cer voie”."""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_kids import (
    ChannelVideosResponse,
    Decision,
    KidEventKind,
    KidSearchItem,
    KidSearchResponse,
    TargetKind,
)
from app.db import new_id
from app.db_kids import KidDevice
from app.family import errors
from app.kids import danger, events, youtube
from app.kids.access import KidAccess, require_notice, still_open
from app.kids.decisions import OPEN_TIER, load_rules
from app.kids.pause import is_paused
from app.kids.policy import open_targets
from app.kids.usage import minutes_today

log = logging.getLogger("vatra.kids.search")

SEARCH_TIER = 2
_per_kid = SlidingWindowLimiter(limit=30, window_s=60 * 60)

_NO_SEARCH = "Căutarea nu e pornită pentru tine. Alege din ce au pus părinții."
_EMPTY = "Scrie ce vrei să cauți."
_TOO_MANY = "Ai căutat de multe ori în ultima oră. Mai încearcă puțin mai târziu."
_CLOSED = "Zona copilului s-a închis între timp."
_NOT_APPROVED = "Canalul acesta nu e încă aprobat. Poți cere voie."


def search(db: Session, access: KidAccess, device: KidDevice, query: str, now: datetime) -> KidSearchResponse:
    """403 la treapta 1, 409 fără informare, 429 peste 30 pe oră, 503 fără cheia YouTube.

    La o căutare care cere ajutor, textul nu pleacă la YouTube și nu se salvează: copilul vede doar cardul.
    """
    kid = access.kid
    if access.settings.tier < SEARCH_TIER:
        raise errors.forbidden(_NO_SEARCH)
    require_notice(access)
    query = events.clean_query(query)
    if not query:
        raise errors.invalid(_EMPTY)
    if _per_kid.blocked(kid.id):
        raise errors.too_many(_TOO_MANY)
    _per_kid.hit(kid.id)
    paused = is_paused(device, now)
    if not paused:   # în „Pauză pentru adulți” nu se verifică și nu se notează nimic
        db.commit()   # eliberează conexiunea cât durează modelul
        checked = danger.assess(query)
        if not still_open(db, access):
            raise errors.conflict(_CLOSED)
        fields = events.search_fields(query, checked)
        if fields is None:
            card = events.respond(db, kid.id, [checked], now)
            db.commit()
            return KidSearchResponse(items=[], help=card)
        youtube.require_search()
        events.save(db, [events.event_row(kid.id, device, new_id("srv"), KidEventKind.SEARCH, now, **fields)])
    youtube.require_search()
    db.commit()
    items = youtube.search(db, query, now)
    rules = load_rules(db, kid.id, access.settings.tier)
    pending = set(open_targets(db, kid.id))
    limit = access.settings.daily_minutes
    has_time = limit is None or minutes_today(db, kid, now) < limit
    log.info("kids.search kid_id=%s device_id=%s results=%d", kid.id, device.device_id, len(items))
    return KidSearchResponse(
        items=[
            KidSearchItem(
                item=item,
                allowed=paused or (has_time and rules.video_allowed(item.target, item.channel_id)),
                pending=item.target in pending or item.channel_id in pending,
            )
            for item in items
        ]
    )


def channel_videos(db: Session, access: KidAccess, channel_id: str, now: datetime) -> ChannelVideosResponse:
    """Ultimele video-uri ale canalului, fără cele blocate; 403 dacă nu e aprobat (la treapta 3: dacă e blocat)."""
    rules = load_rules(db, access.kid.id, access.settings.tier)
    decision = rules.decision(TargetKind.CHANNEL, channel_id)
    if decision is Decision.DENY or (decision is None and rules.tier < OPEN_TIER):
        raise errors.forbidden(_NOT_APPROVED)
    db.commit()
    videos = youtube.channel_videos(db, channel_id, now)
    return ChannelVideosResponse(items=[item for item in videos if rules.video_allowed(item.target, channel_id)])
