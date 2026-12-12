"""Conturile: intrarea cu nume și parolă, recuperarea, parola și dispozitivele mele.

`/account/*` merge fără token; `/me/*` cere unul. Numele, parola și codul circulă doar în corp, niciodată în
cale sau în log. Regulile stau în `app/accounts/`; ce e al copilului, în `app/kids/login.py`.
"""

from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request, status
from sqlalchemy.orm import Session

from app.accounts import devices, service
from app.api.auth import current_device, current_member
from app.api.ratelimit import client_keys
from app.api.routes_kids import run
from app.contracts import AcceptResponse, OkResponse
from app.contracts_accounts import (
    AccountCreate,
    AccountCreated,
    AccountOut,
    LoginKind,
    LoginRequest,
    MyDeviceOut,
    PasswordChange,
    PasswordConfirm,
    RecoverRequest,
    RecoverResponse,
    RecoveryCodeOut,
)
from app.db import Device, Family, Member, get_db, utcnow
from app.db_accounts import Account
from app.family import errors
from app.family.session import accept_response
from app.kids import login as kid_login

router = APIRouter(tags=["account"])

_PHONE_OR_WEB = (LoginKind.PHONE, LoginKind.WEB)
_KIDS_ONLY = "Aici intră copilul, cu contul pe care i l-ai făcut în „Copiii mei”."
_GUARDIAN_SETS = "Contul și parola copilului le pune părintele, din „Copiii mei”."
_GONE = "Contul acesta nu mai e legat de o familie."


def adult_or_elder(member: Member = Depends(current_member)) -> Member:
    """Dependență: rutele prin care îmi schimb singur contul nu sunt pentru copii."""
    if member.is_minor:
        raise HTTPException(status.HTTP_403_FORBIDDEN, _GUARDIAN_SETS)
    return member


# --------------------------------------------------------------- fără token


@router.post("/account/login", response_model=AcceptResponse)
def login(body: LoginRequest, request: Request, db: Session = Depends(get_db)) -> AcceptResponse:
    """Același om, pe un dispozitiv nou. 422 nume sau parolă greșite, 429 după prea multe încercări."""
    client = client_keys(request)
    return run(
        db,
        lambda: _enter(db, service.login(db, client, body.username, body.password), body.kind, body.label, utcnow())[0],
    )


@router.post("/account/recover", response_model=RecoverResponse)
def recover(body: RecoverRequest, request: Request, db: Session = Depends(get_db)) -> RecoverResponse:
    """Parolă nouă cu codul de recuperare; întoarce alt cod, fiindcă acela nu mai merge."""
    client = client_keys(request)

    def action() -> RecoverResponse:
        now = utcnow()
        account, code = service.recover(db, client, body.username, body.recovery_code, body.new_password, now)
        session, device = _enter(db, account, body.kind, body.label, now)
        if body.logout_others:
            devices.disconnect_others(db, account.member_id, device.id, now)
        return RecoverResponse(session=session, recovery_code=code)

    return run(db, action)


def _enter(
    db: Session, account: Account, kind: LoginKind, raw_label: str | None, now: datetime
) -> tuple[AcceptResponse, Device]:
    member = db.get(Member, account.member_id)
    family = db.get(Family, member.family_id) if member is not None else None
    if member is None or family is None:
        raise errors.conflict(_GONE)
    label = devices.clean_label(raw_label, kind)
    if member.is_minor:
        token, device = kid_login.open_device(db, member, kind, label, now)
    elif kind in _PHONE_OR_WEB:
        token, device = devices.open_device(db, member.id, kind, label, now)
    else:
        raise errors.forbidden(_KIDS_ONLY)
    return accept_response(db, member, family, token, with_people=kind in _PHONE_OR_WEB), device


# ----------------------------------------------------------------- contul meu


@router.get("/me/account", response_model=AccountOut)
def my_account(member: Member = Depends(current_member), db: Session = Depends(get_db)) -> AccountOut:
    account = service.of_member(db, member.id)
    return AccountOut(username=account.username if account else None, managed_by_guardian=member.is_minor)


@router.post("/me/account", response_model=AccountCreated, status_code=status.HTTP_201_CREATED)
def create_account(
    body: AccountCreate, member: Member = Depends(adult_or_elder), db: Session = Depends(get_db)
) -> AccountCreated:
    """O singură dată; 409 dacă am deja cont sau dacă numele e luat."""
    account, code = run(db, lambda: service.create(db, member, body.username, body.password, utcnow()))
    return AccountCreated(username=account.username, recovery_code=code)


@router.post("/me/account/password", response_model=RecoveryCodeOut)
def change_password(
    body: PasswordChange,
    _member: Member = Depends(adult_or_elder),
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> RecoveryCodeOut:
    """Întoarce și un cod de recuperare nou; cel vechi nu mai merge."""

    def action() -> str:
        now = utcnow()
        code = service.change_password(db, device.member_id, body.current_password, body.new_password, now)
        if body.logout_others:
            devices.disconnect_others(db, device.member_id, device.id, now)
        return code

    return RecoveryCodeOut(recovery_code=run(db, action))


@router.post("/me/account/recovery-code", response_model=RecoveryCodeOut)
def renew_recovery_code(
    body: PasswordConfirm, member: Member = Depends(adult_or_elder), db: Session = Depends(get_db)
) -> RecoveryCodeOut:
    """Codul pierdut se înlocuiește; cel vechi nu mai merge."""
    code = run(db, lambda: service.renew_recovery_code(db, member.id, body.current_password))
    return RecoveryCodeOut(recovery_code=code)


# ---------------------------------------------------------- dispozitivele mele


@router.get("/me/devices", response_model=list[MyDeviceOut])
def my_devices(
    _member: Member = Depends(adult_or_elder),
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> list[MyDeviceOut]:
    return devices.list_mine(db, device)


@router.delete("/me/devices/{device_id}", response_model=OkResponse)
def disconnect_device(
    device_id: str,
    _member: Member = Depends(adult_or_elder),
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Un telefon pierdut sau vândut: tokenul lui primește apoi 401."""
    run(db, lambda: devices.disconnect(db, device, device_id, utcnow()))
    return OkResponse()
