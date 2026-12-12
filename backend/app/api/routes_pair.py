"""Zona copilului: conectarea unui TV sau a extensiei (/pair/*), fără token.

Dispozitivul arată codul și întreabă la `poll_seconds`. Tutorele scrie codul prin `POST /kids/{id}/devices`.
Codul și secretul circulă doar în corp, niciodată în cale sau în log.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, Request
from sqlalchemy.orm import Session

from app.api.ratelimit import client_keys
from app.api.routes_kids import run
from app.contracts_kids import PairPollRequest, PairPollResponse, PairStartRequest, PairStartResponse
from app.db import get_db, utcnow
from app.kids import pairing

router = APIRouter(tags=["kids"])


@router.post("/pair/start", response_model=PairStartResponse)
def pair_start(body: PairStartRequest, request: Request, db: Session = Depends(get_db)) -> PairStartResponse:
    """Un cod nou, valabil 10 minute; 429 la prea multe coduri cerute din același loc."""
    client = client_keys(request)
    pairing.pair_starts.refuse_if_blocked(client)
    pairing.pair_starts.record(client)
    return run(db, lambda: pairing.start(db, body, utcnow()))


@router.post("/pair/poll", response_model=PairPollResponse)
def pair_poll(body: PairPollRequest, db: Session = Depends(get_db)) -> PairPollResponse:
    """READY o singură dată, cu sesiunea dispozitivului; 404 secret necunoscut, 410 expirat sau folosit."""
    return run(db, lambda: pairing.poll(db, body.poll_secret, utcnow()))
