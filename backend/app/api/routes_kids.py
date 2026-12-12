"""Zona copilului: tutorele (/kids/*).

Rute subțiri: accesul îl verifică `guardian_access` (404 din altă familie, 403 fără drept de tutore), iar
regulile stau în `app/kids/`. Profilul și propunerea de treaptă sunt în `routes_kid_profile.py`.
"""

from __future__ import annotations

from collections.abc import Callable
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.api.auth import current_member
from app.api.ratelimit import TOO_MANY, SlidingWindowLimiter, client_keys
from app.contracts import OkResponse, Role
from app.contracts_accounts import PairPreview
from app.contracts_kids import (
    HISTORY_DAYS,
    ApprovalCreate,
    ApprovalOut,
    GuardianAdd,
    HistoryResponse,
    KidAlertOut,
    KidClaim,
    KidCreate,
    KidOut,
    KidRequestOut,
    KidSettingsUpdate,
    KidsResponse,
    LookupRequest,
    LookupResponse,
    PairClaimRequest,
    RequestAnswer,
)
from app.db import Member, get_db, utcnow
from app.family.errors import FamilyError
from app.kids import alerts, approvals, guardian_offers, guardians, pairing, requests, youtube
from app.kids import devices as kid_devices
from app.kids import history as kid_history
from app.kids.access import KidAccess, guardian_access

router = APIRouter(tags=["kids"])

T = TypeVar("T")

_ONLY_ADULTS = "Doar un adult al familiei poate căuta ce e la un link."
_WRONG_CODE = (status.HTTP_404_NOT_FOUND, status.HTTP_410_GONE)
# Fiecare link nou poate însemna o cerere către YouTube.
_lookups = SlidingWindowLimiter(limit=60, window_s=5 * 60)


def run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit (și la citiri: datele YouTube noi se păstrează).

    O eroare a regulilor devine HTTPException, cu rollback.
    """
    try:
        result = action()
    except (FamilyError, youtube.YoutubeError) as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


def _card(db: Session, access: KidAccess) -> KidOut:
    return run(db, lambda: guardians.kid_out(db, access.kid, access.settings, utcnow()))


# ------------------------------------------------------------- „Copiii mei”


@router.get("/kids", response_model=KidsResponse)
def get_kids(member: Member = Depends(current_member), db: Session = Depends(get_db)) -> KidsResponse:
    return run(db, lambda: guardians.list_kids(db, member, utcnow()))


@router.post("/kids", response_model=KidOut, status_code=status.HTTP_201_CREATED)
def create_kid(
    body: KidCreate, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> KidOut:
    """Un copil fără telefon; 403 dacă nu sunt adult."""
    now = utcnow()
    kid, settings = run(db, lambda: guardians.create_kid(db, member, body, now))
    return run(db, lambda: guardians.kid_out(db, kid, settings, now))


@router.post("/kids/lookup", response_model=LookupResponse)
def lookup(
    body: LookupRequest, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> LookupResponse:
    """Ce e la linkul acesta, înainte de aprobare; linkul nu intră în log."""
    if member.role != Role.ADULT.value:
        raise HTTPException(status.HTTP_403_FORBIDDEN, _ONLY_ADULTS)
    if _lookups.blocked(member.id):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, TOO_MANY)
    _lookups.hit(member.id)
    return run(db, lambda: youtube.lookup(db, body.url, utcnow()))


@router.post("/kids/{kid_id}/claim", response_model=KidOut)
def claim_kid(
    kid_id: str, body: KidClaim, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> KidOut:
    """404 alt minor, 403 dacă nu sunt adultul care a creat familia, 409 dacă are deja tutore."""
    now = utcnow()
    kid, settings = run(db, lambda: guardians.claim_kid(db, member, kid_id, body, now))
    return run(db, lambda: guardians.kid_out(db, kid, settings, now))


@router.delete("/kids/{kid_id}", response_model=OkResponse)
def delete_zone(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> OkResponse:
    run(db, lambda: guardians.delete_zone(db, access, utcnow()))
    return OkResponse()


@router.post("/kids/{kid_id}/guardians", response_model=KidOut)
def add_guardian(
    body: GuardianAdd, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> KidOut:
    """Doar o propunere: devine tutore când acceptă. 404 om din altă familie, 422 dacă nu e adult."""
    run(db, lambda: guardian_offers.offer(db, access, body.member_id, utcnow()))
    return _card(db, access)


@router.delete("/kids/{kid_id}/guardians/{member_id}", response_model=OkResponse)
def remove_guardian(
    member_id: str, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> OkResponse:
    """Și pentru o propunere fără răspuns. 409 pentru ultimul tutore."""
    run(db, lambda: guardians.remove_guardian(db, access, member_id, utcnow()))
    return OkResponse()


@router.put("/kids/{kid_id}/settings", response_model=KidOut)
def update_settings(
    body: KidSettingsUpdate, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> KidOut:
    run(db, lambda: guardians.update_settings(db, access, body, utcnow()))
    return _card(db, access)


# ------------------------------------------------------------- dispozitivele


@router.post("/kids/{kid_id}/devices", response_model=OkResponse)
def connect_device(
    body: PairClaimRequest,
    request: Request,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Codul de pe ecran: 404 necunoscut, 410 expirat sau folosit, 429 după prea multe greșeli."""
    _with_code(db, request, access, lambda: pairing.claim(db, access, body.code, utcnow()))
    return OkResponse()


@router.post("/kids/{kid_id}/devices/preview", response_model=PairPreview)
def preview_device(
    body: PairClaimRequest,
    request: Request,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> PairPreview:
    """Ce dispozitiv arată codul, înainte de conectare. Greșelile se numără împreună cu cele de la conectare."""
    return _with_code(db, request, access, lambda: pairing.preview(db, body.code, utcnow()))


def _with_code(db: Session, request: Request, access: KidAccess, action: Callable[[], T]) -> T:
    client = client_keys(request)
    pairing.claim_failures_client.refuse_if_blocked(client)
    if pairing.claim_failures_guardian.blocked(access.caller.id):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, TOO_MANY)
    try:
        return run(db, action)
    except HTTPException as exc:
        if exc.status_code in _WRONG_CODE:
            pairing.claim_failures_client.record(client)
            pairing.claim_failures_guardian.hit(access.caller.id)
        raise


@router.delete("/kids/{kid_id}/devices/{device_id}", response_model=OkResponse)
def disconnect_device(
    device_id: str, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> OkResponse:
    """TV, extensie sau telefon: tokenul lui primește apoi 401."""
    run(db, lambda: kid_devices.disconnect(db, access, device_id, utcnow()))
    return OkResponse()


# ------------------------------------------------------ aprobările și cererile


@router.get("/kids/{kid_id}/approvals", response_model=list[ApprovalOut])
def get_approvals(
    access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> list[ApprovalOut]:
    return run(db, lambda: approvals.list_approvals(db, access.kid.id, utcnow()))


@router.post("/kids/{kid_id}/approvals", response_model=ApprovalOut)
def approve(
    body: ApprovalCreate, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> ApprovalOut:
    """Adaugă sau înlocuiește decizia pe aceeași țintă; 422 dacă ținta nu are forma felului ei."""
    now = utcnow()
    row = run(db, lambda: approvals.approve(db, access, body, now))
    return run(db, lambda: approvals.approvals_out(db, [row], now)[0])


@router.delete("/kids/{kid_id}/approvals/{approval_id}", response_model=OkResponse)
def remove_approval(
    approval_id: str, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> OkResponse:
    run(db, lambda: approvals.remove(db, access, approval_id, utcnow()))
    return OkResponse()


@router.get("/kids/{kid_id}/requests", response_model=list[KidRequestOut])
def get_requests(
    access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> list[KidRequestOut]:
    """Doar cererile fără răspuns."""
    return run(db, lambda: requests.list_open(db, access.kid.id, utcnow()))


@router.post("/kids/{kid_id}/requests/{request_id}/answer", response_model=OkResponse)
def answer_request(
    request_id: str,
    body: RequestAnswer,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    """404 cerere necunoscută, 409 dacă a răspuns deja alt tutore."""
    run(db, lambda: requests.answer(db, access, request_id, body, utcnow()))
    return OkResponse()


# ------------------------------------------------------- istoricul și alertele


@router.get("/kids/{kid_id}/history", response_model=HistoryResponse)
def get_history(
    days: int = Query(default=7, ge=1, le=HISTORY_DAYS),
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> HistoryResponse:
    return run(db, lambda: kid_history.history(db, access.kid, days, utcnow()))


@router.delete("/kids/{kid_id}/history", response_model=OkResponse)
def clear_history(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> OkResponse:
    """Evenimentele, alertele și profilurile; aprobările și setările rămân."""
    run(db, lambda: kid_history.clear(db, access.kid.id))
    return OkResponse()


@router.get("/kids/{kid_id}/alerts", response_model=list[KidAlertOut])
def get_alerts(
    access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> list[KidAlertOut]:
    return run(db, lambda: alerts.list_alerts(db, access.kid.id))


@router.post("/kids/{kid_id}/alerts/seen", response_model=OkResponse)
def alerts_seen(
    body: EmptyRequest | None = None,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    run(db, lambda: alerts.mark_seen(db, access.kid.id, utcnow()))
    return OkResponse()
