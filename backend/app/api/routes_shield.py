"""Scutul dinamic: liste, clasificare, contestații, starea scutului (WP-A3).

`classify` și `appeals` nu salvează și nu loghează identitatea membrului lângă domeniu:
membrul servește doar la autentificare. `status` pleacă spre familie numai prin poartă.
"""

from __future__ import annotations

import logging
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.concurrency import run_in_threadpool
from sqlalchemy.orm import Session

from app import gate
from app.api.auth import current_member
from app.contracts import (
    AppealRequest,
    AppealResponse,
    ClassifyRequest,
    ClassifyResponse,
    DecisionResponse,
    ShieldListsResponse,
    ShieldStatusRequest,
    SignalType,
)
from app.db import Member, get_db, utcnow
from app.shield.appeals import create_appeal as insert_appeal
from app.shield.classify import classify
from app.shield.lists import MAX_SINCE, list_changes
from app.shield.names import verdict_key

router = APIRouter(tags=["shield"])
log = logging.getLogger("vatra.shield.api")

SHIELD_SIGNAL_PREFIX = "sig_shield_"
_ONLY_MINOR = "Doar telefonul unui minor, cu scutul pornit, trimite starea scutului."
_LISTS_ONLY_MINOR = "Lista scutului se descarcă doar pe telefonul cu scutul (al unui minor)."
_SHIELD_ONLY_MINOR = "Scutul rulează doar pe telefonul unui minor."


def _require_minor(member: Member, detail: str) -> None:
    if not member.is_minor:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=detail)


@router.get("/shield/lists", response_model=ShieldListsResponse)
def get_lists(
    since: int = Query(default=0, ge=0, le=MAX_SINCE),
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ShieldListsResponse:
    # Verdictele AI vin din domeniile încercate de minori: un adult din familie nu le vede.
    _require_minor(member, _LISTS_ONLY_MINOR)
    return list_changes(db, since)


@router.post("/shield/classify", response_model=ClassifyResponse)
async def classify_domain(
    body: ClassifyRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ClassifyResponse:
    _require_minor(member, _SHIELD_ONLY_MINOR)
    # Sesiunea cererii a servit doar autentificării: o închidem, ca să nu țină o conexiune
    # din pool cât durează fetch-ul și modelul (până la ~9 s). classify își deschide singur
    # sesiuni scurte. Membrul nu ajunge în classify.
    await run_in_threadpool(db.close)
    return await classify(body.domain)


@router.post("/shield/appeals", response_model=AppealResponse)
def create_appeal(
    body: AppealRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> AppealResponse:
    _require_minor(member, _SHIELD_ONLY_MINOR)
    appeal_id = insert_appeal(db, verdict_key(body.domain), body.reason)
    db.commit()
    log.info("shield.appeal created appeal_id=%s", appeal_id)
    return AppealResponse(appeal_id=appeal_id)


@router.post("/shield/status", response_model=DecisionResponse)
def report_shield_status(
    body: ShieldStatusRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> DecisionResponse:
    _require_minor(member, _ONLY_MINOR)
    signal = {
        "signal_id": SHIELD_SIGNAL_PREFIX + uuid4().hex,
        "type": SignalType.SHIELD_STATUS.value,
        "subject_id": member.id,
        "active": body.active,
        "created_at": utcnow().isoformat(),
    }
    result = gate.submit(db, signal, auto=False)
    db.commit()
    return DecisionResponse(decision=result.decision)
