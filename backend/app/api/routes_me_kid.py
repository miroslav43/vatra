"""Zona copilului, partea copilului: `/v1/me/kid/*`, de pe TV, extensie sau telefon.

Profilul lui e în `routes_kid_profile.py`. Regulile sunt în `app/kids/`; nimic din ce caută sau vede
copilul nu apare în cale, în query sau în log. `GET /kid-ext/removed` e pagina pe care o deschide Chrome
după scoaterea extensiei: fără token, cu o cheie semnată (vezi `kids/policy.py`).
"""

from __future__ import annotations

from collections.abc import Callable
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException, Query
from fastapi.responses import HTMLResponse
from sqlalchemy.orm import Session

from app.contracts import OkResponse
from app.contracts_kids import (
    AdultPauseRequest,
    AdultPauseResponse,
    ChannelVideosRequest,
    ChannelVideosResponse,
    KidEventsRequest,
    KidEventsResponse,
    KidPolicy,
    KidRequestCreate,
    KidRequestOut,
    KidSearchRequest,
    KidSearchResponse,
    NoticeSeen,
)
from app.db import get_db, utcnow
from app.family.errors import FamilyError
from app.kids import asks, events, pause, policy, search
from app.kids.access import KidAccess, kid_access
from app.kids.youtube import YoutubeError

router = APIRouter(tags=["kids"])

T = TypeVar("T")

_REMOVED_PAGE = """<!doctype html>
<html lang="ro"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Vatra</title><style>body{font:1.25rem/1.6 system-ui,sans-serif;max-width:32rem;margin:20vh auto;padding:0 1.5rem;
color:#2b2420;background:#fbf7f2}</style></head>
<body><p>Extensia Vatra a fost scoasă. Un părinte a fost anunțat.</p></body></html>
"""
_REMOVED_HEADERS = {
    "Cache-Control": "no-store",
    "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
    "Referrer-Policy": "no-referrer",
    "X-Content-Type-Options": "nosniff",
}


def _run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit; o eroare a regulilor sau YouTube devine HTTPException, cu rollback."""
    try:
        result = action()
    except (FamilyError, YoutubeError) as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


@router.get("/me/kid/policy", response_model=KidPolicy)
def get_policy(access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)) -> KidPolicy:
    """Tot ce îi trebuie dispozitivului ca să hotărască singur; 409 dacă zona nu e pornită."""
    now = utcnow()
    device = _run(db, lambda: policy.ensure_device(db, access, now))
    return policy.build(db, access, device, now)


@router.post("/me/kid/notice", response_model=OkResponse)
def post_notice(
    body: NoticeSeen, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> OkResponse:
    _run(db, lambda: policy.accept_notice(db, access, body.text_version, utcnow()))
    return OkResponse()


@router.post("/me/kid/events", response_model=KidEventsResponse)
def post_events(
    body: KidEventsRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> KidEventsResponse:
    now = utcnow()
    return _run(
        db, lambda: events.receive(db, access, policy.ensure_device(db, access, now), body.events, now)
    )


@router.post("/me/kid/requests", response_model=KidRequestOut)
def post_request(
    body: KidRequestCreate, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> KidRequestOut:
    """Cel mult ~15 secunde: agentul răspunde pe loc la cazurile clare, restul rămân OPEN, la un tutore."""
    now = utcnow()
    asked = _run(db, lambda: asks.ask(db, access, body, now))
    return asks.request_out(db, asked, now)


@router.post("/me/kid/search", response_model=KidSearchResponse)
def post_search(
    body: KidSearchRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> KidSearchResponse:
    now = utcnow()
    return _run(db, lambda: search.search(db, access, policy.ensure_device(db, access, now), body.query, now))


@router.post("/me/kid/channel", response_model=ChannelVideosResponse)
def post_channel(
    body: ChannelVideosRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> ChannelVideosResponse:
    return _run(db, lambda: search.channel_videos(db, access, body.channel_id, utcnow()))


@router.post("/me/kid/pause", response_model=AdultPauseResponse)
def post_pause(
    body: AdultPauseRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> AdultPauseResponse:
    now = utcnow()
    until = _run(db, lambda: pause.start(db, access, policy.ensure_device(db, access, now), body.pin, now))
    return AdultPauseResponse(paused_until=until)


@router.post("/me/kid/pin", response_model=OkResponse)
def post_pin(
    body: AdultPauseRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> OkResponse:
    """E lângă dispozitiv un părinte? Doar verifică PIN-ul, cu aceleași limite ca pauza; nu schimbă nimic."""
    _run(db, lambda: pause.check_pin(access, policy.ensure_device(db, access, utcnow()).device_id, body.pin))
    return OkResponse()


@router.delete("/me/kid/pause", response_model=OkResponse)
def delete_pause(access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)) -> OkResponse:
    _run(db, lambda: pause.end(db, policy.ensure_device(db, access, utcnow())))
    return OkResponse()


@router.get("/kid-ext/removed", response_class=HTMLResponse, include_in_schema=False)
def get_removed(d: str = Query(default="", max_length=300), db: Session = Depends(get_db)) -> HTMLResponse:
    """Aceeași pagină și pentru o cheie greșită: nu spunem cui întreabă dacă a nimerit."""
    _run(db, lambda: policy.mark_removed(db, d, utcnow()))
    return HTMLResponse(_REMOVED_PAGE, headers=_REMOVED_HEADERS)
