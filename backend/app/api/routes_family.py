"""Familia, invitațiile și dispozitivele.

`POST /families` nu cere Bearer (cine creează familia nu are încă un dispozitiv): creează
familia, primul membru ADULT și dispozitivul lui și întoarce tokenul, ca `accept`.
`POST /families/{id}/invites` e permisă doar membrilor ADULT ai acelei familii.
"""

from __future__ import annotations

import logging
import re

from fastapi import APIRouter, Depends, HTTPException, Request, status
from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.api import EmptyRequest, dns_tokens
from app.api.ratelimit import client_keys, family_creations, family_creations_alert, invite_failures
from app.api.auth import current_device, current_member, issue_device_token
from app.contracts import (
    AcceptResponse,
    CreateFamilyRequest,
    CreateInviteRequest,
    FamilyOut,
    InviteOut,
    MemberOut,
    OkResponse,
    PersonRef,
    PushTokenRequest,
    Role,
)
from app.db import Device, Family, Invite, Member, SupportLink, get_db, new_id, utcnow
from app.family.errors import FamilyError
from app.family.membership import create_family as create_family_rows
from app.family.membership import create_invite as create_invite_row
from app.kids.policy import device_removed

log = logging.getLogger(__name__)

router = APIRouter(tags=["family"])

_INVITE_CODE = re.compile(r"[A-Z0-9]{4,32}")


@router.post("/families", response_model=AcceptResponse, status_code=status.HTTP_201_CREATED)
def create_family(
    body: CreateFamilyRequest, request: Request, db: Session = Depends(get_db)
) -> AcceptResponse:
    """Familie nouă cu primul membru ADULT; fără Bearer, întoarce tokenul dispozitivului."""
    client = client_keys(request)
    family_creations.refuse_if_blocked(client)  # fără token: nu se creează familii în masă
    family_creations.record(client)
    if family_creations_alert.blocked("*"):
        log.warning("ratelimit.family_creations_high window=1h")  # doar semnal pentru echipă
    family_creations_alert.hit("*")
    token, token_hash = issue_device_token()
    try:
        created = create_family_rows(db, body, token_hash, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    member, family = created.member, created.family
    response = AcceptResponse(
        device_token=token,
        member=MemberOut(
            id=member.id, display_name=member.display_name, role=Role(member.role), is_minor=member.is_minor
        ),
        family=FamilyOut(id=family.id, name=family.name),
        helpers=[],
        supported=[],
    )
    db.commit()
    return response


@router.post(
    "/families/{family_id}/invites",
    response_model=InviteOut,
    status_code=status.HTTP_201_CREATED,
)
def create_invite(
    family_id: str,
    body: CreateInviteRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> InviteOut:
    """Cod de unică folosință, valabil 7 zile, pentru un rol; doar adulții familiei."""
    try:
        invite = create_invite_row(db, family_id, member, body, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return invite


@router.post("/invites/{code}/accept", response_model=AcceptResponse)
def accept_invite(
    code: str,
    request: Request,
    body: EmptyRequest | None = None,
    db: Session = Depends(get_db),
) -> AcceptResponse:
    """Intră în familie cu un cod; creează un dispozitiv nou și întoarce tokenul lui."""
    client = client_keys(request)
    invite_failures.refuse_if_blocked(client)  # un cod nu se poate ghici prin încercări
    try:
        invite = _load_invite(db, code)
    except HTTPException as exc:
        if exc.status_code in (status.HTTP_404_NOT_FOUND, status.HTTP_410_GONE):
            invite_failures.record(client)
        raise
    member = _member_for_invite(db, invite)
    family = db.get(Family, member.family_id)
    if family is None:
        raise HTTPException(status.HTTP_409_CONFLICT, "Familia acestei invitații nu mai există.")

    token, token_hash = issue_device_token()
    now = utcnow()
    device = Device(
        id=new_id("dev"),
        member_id=member.id,
        token_hash=token_hash,
        created_at=now,
        last_seen_at=now,
    )
    db.add(device)
    invite.uses += 1

    response = AcceptResponse(
        device_token=token,
        member=MemberOut(
            id=member.id,
            display_name=member.display_name,
            role=Role(member.role),
            is_minor=member.is_minor,
        ),
        family=FamilyOut(id=family.id, name=family.name),
        helpers=_helpers_of(db, member.id),
        supported=_supported_by(db, member.id),
    )
    db.commit()
    log.info("invite.accepted member_id=%s device_id=%s", member.id, device.id)
    return response


@router.post("/devices/push-token", response_model=OkResponse)
def register_push_token(
    body: PushTokenRequest,
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Tokenul FCM al dispozitivului; același token nu rămâne pe două dispozitive."""
    db.execute(
        update(Device)
        .where(Device.push_token == body.push_token, Device.id != device.id)
        .values(push_token=None)
    )
    device.push_token = body.push_token
    db.commit()
    log.info("device.push_token_registered device_id=%s", device.id)
    return OkResponse()


@router.post("/devices/logout", response_model=OkResponse)
def logout_device(
    body: EmptyRequest | None = None,
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> OkResponse:
    """„Ieși”: revocă doar dispozitivul din spatele tokenului; după asta tokenul primește 401."""
    now = utcnow()
    device_removed(db, device.id, now)  # un TV sau o extensie de copil: tutorii află că a ieșit
    device.revoked_at = now
    device.push_token = None
    db.flush()
    others = db.scalar(
        select(func.count(Device.id)).where(Device.member_id == device.member_id, Device.revoked_at.is_(None))
    )
    if not others:
        dns_tokens.revoke(db, device.member_id)  # ultimul dispozitiv: și adresa DNS de familie se oprește
    db.commit()
    log.info("device.logged_out device_id=%s", device.id)
    return OkResponse()


# ----------------------------------------------------------------- ajutoare


def _load_invite(db: Session, code: str) -> Invite:
    normalized = code.strip().upper()
    invite = None
    if _INVITE_CODE.fullmatch(normalized):
        invite = db.scalar(select(Invite).where(Invite.code == normalized).with_for_update())
    if invite is None:
        raise HTTPException(
            status.HTTP_404_NOT_FOUND,
            "Codul de invitație nu există. Verifică literele și cifrele.",
        )
    if invite.expires_at is not None and invite.expires_at <= utcnow():
        raise HTTPException(status.HTTP_410_GONE, "Codul de invitație a expirat. Cere unul nou.")
    if invite.max_uses is not None and invite.uses >= invite.max_uses:
        raise HTTPException(
            status.HTTP_410_GONE, "Codul de invitație a fost deja folosit. Cere unul nou."
        )
    return invite


def _member_for_invite(db: Session, invite: Invite) -> Member:
    if invite.member_id is not None:
        member = db.get(Member, invite.member_id)
        if member is None:
            raise HTTPException(
                status.HTTP_409_CONFLICT, "Invitația nu mai corespunde unui membru al familiei."
            )
        return member
    member = Member(
        id=new_id("mem"),
        family_id=invite.family_id,
        display_name=invite.display_name,
        role=invite.role,
        is_minor=invite.role == Role.MINOR,
        created_at=utcnow(),
    )
    db.add(member)
    db.flush()
    invite.member_id = member.id
    return member


def _helpers_of(db: Session, member_id: str) -> list[PersonRef]:
    rows = db.execute(
        select(Member.id, Member.display_name)
        .join(SupportLink, SupportLink.helper_id == Member.id)
        .where(SupportLink.supported_id == member_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name)
    )
    return [PersonRef(id=row.id, display_name=row.display_name) for row in rows]


def _supported_by(db: Session, member_id: str) -> list[PersonRef]:
    rows = db.execute(
        select(Member.id, Member.display_name)
        .join(SupportLink, SupportLink.supported_id == Member.id)
        .where(SupportLink.helper_id == member_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name)
    )
    return [PersonRef(id=row.id, display_name=row.display_name) for row in rows]
