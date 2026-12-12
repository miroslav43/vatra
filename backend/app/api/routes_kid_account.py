"""Zona copilului: contul pus de tutore, propunerea de a fi tutore și ieșirea cu PIN de pe telefonul copilului."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.accounts import service as accounts
from app.api.auth import current_member
from app.api.routes_kids import run
from app.contracts import OkResponse
from app.contracts_accounts import GuardianAccept, KidAccountUpdate, KidLogoutRequest
from app.contracts_kids import GUARDIAN_CONSENT_VERSION, KidOut
from app.db import Member, get_db, utcnow
from app.kids import devices, guardian_offers, guardians
from app.kids.access import KidAccess, guardian_access, kid_access

router = APIRouter(tags=["kids"])

_OLD_CONSENT = "Textul acordului s-a schimbat. Actualizează aplicația și citește-l din nou."
_NO_OFFER = "Propunerea nu mai există."


@router.put("/kids/{kid_id}/account", response_model=KidOut)
def set_account(
    body: KidAccountUpdate, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> KidOut:
    """Cu ce intră copilul pe telefonul lui, pe TV sau în browser. 409 dacă numele e luat."""

    def action() -> KidOut:
        now = utcnow()
        accounts.set_for_kid(db, access.kid, body.username, body.password, access.caller.id, now)
        if body.logout_devices:
            devices.disconnect_all(db, access, now)
        return guardians.kid_out(db, access.kid, access.settings, now)

    return run(db, action)


@router.post("/kids/{kid_id}/guardian-offer", response_model=KidOut)
def accept_offer(
    kid_id: str, body: GuardianAccept, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> KidOut:
    """Cel propus a citit acordul și devine tutore; 404 dacă propunerea nu mai e valabilă."""
    if body.consent_version != GUARDIAN_CONSENT_VERSION:
        raise HTTPException(status.HTTP_409_CONFLICT, _OLD_CONSENT)

    def action() -> KidOut:
        now = utcnow()
        kid, settings = guardian_offers.accept(db, member, kid_id, body.consent_version, now)
        return guardians.kid_out(db, kid, settings, now)

    return run(db, action)


@router.delete("/kids/{kid_id}/guardian-offer", response_model=OkResponse)
def decline_offer(
    kid_id: str, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> OkResponse:
    if not run(db, lambda: guardian_offers.withdraw(db, kid_id, member.id)):
        raise HTTPException(status.HTTP_404_NOT_FOUND, _NO_OFFER)
    return OkResponse()


@router.post("/me/kid/logout", response_model=OkResponse)
def logout_phone(
    body: KidLogoutRequest, access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)
) -> OkResponse:
    """„Ieși din cont” de pe telefonul copilului: 403 la PIN greșit, 409 dacă părintele n-a ales unul."""
    run(db, lambda: devices.logout_phone(db, access, body.pin, utcnow()))
    return OkResponse()
