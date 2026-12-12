"""Telefonul copilului: `/me/kid/phone` și `/me/kid/messages` de pe telefonul lui, `/kids/{kid_id}/phone` pentru tutori.

Rute subțiri; regulile sunt în `app/kids/phone/`. Numele aplicațiilor și textele mesajelor circulă doar în corp: calea
ajunge în logul de acces. Televizorul și browserul copilului nu au ce căuta aici (403).
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import replace
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.contracts_kids import KidDeviceKind
from app.contracts_phone import (
    KidPhoneOut,
    MessageCheck,
    MessageCheckOut,
    PhoneMessagesUpdate,
    PhonePolicy,
    PhoneReport,
)
from app.db import get_db, utcnow
from app.family import errors
from app.family.errors import FamilyError
from app.kids.access import KidAccess, guardian_access, kid_access
from app.kids.pause import is_paused
from app.kids.phone import messages, report, view
from app.kids.policy import ensure_device
from app.kids.youtube import YoutubeError

router = APIRouter(tags=["kids"])

T = TypeVar("T")

_ONLY_PHONE = "Asta e doar pentru telefonul copilului."


def _run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit; o eroare a regulilor devine HTTPException, cu rollback."""
    try:
        result = action()
    except (FamilyError, YoutubeError) as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


def phone_access(access: KidAccess = Depends(kid_access), db: Session = Depends(get_db)) -> KidAccess:
    """Dependență pentru rutele telefonului: aceleași verificări ca la `/me/kid/*`, plus 403 pentru TV și browser."""

    def phone() -> KidAccess:
        device = ensure_device(db, access, utcnow())
        if device.kind != KidDeviceKind.PHONE.value:
            raise errors.forbidden(_ONLY_PHONE)
        return replace(access, kid_device=device)

    return _run(db, phone)


# ------------------------------------------------------------- telefonul copilului


@router.get("/me/kid/phone", response_model=PhonePolicy)
def get_phone_policy(access: KidAccess = Depends(phone_access), db: Session = Depends(get_db)) -> PhonePolicy:
    """Ce e oprit; și înainte de informare, fiindcă a hotărât-o deja cineva."""
    return report.policy_out(db, access, access.kid_device, utcnow())


@router.put("/me/kid/phone", response_model=PhonePolicy)
def put_phone(
    body: PhoneReport, access: KidAccess = Depends(phone_access), db: Session = Depends(get_db)
) -> PhonePolicy:
    """409 până la informare."""
    now = utcnow()
    _run(db, lambda: report.receive(db, access, access.kid_device, body, now))
    return report.policy_out(db, access, access.kid_device, now)


@router.post("/me/kid/messages", response_model=MessageCheckOut)
def post_messages(
    body: MessageCheck, access: KidAccess = Depends(phone_access), db: Session = Depends(get_db)
) -> MessageCheckOut:
    """409 dacă verificarea nu e pornită sau informarea nu e citită, 503 dacă modelul nu răspunde."""
    now = utcnow()
    if is_paused(access.kid_device, now):
        return MessageCheckOut()      # „Pauză pentru adulți”: mesajele sunt ale unui adult
    return _run(db, lambda: messages.check(db, access, body, now))


# ------------------------------------------------------------- tutorele


@router.get("/kids/{kid_id}/phone", response_model=KidPhoneOut)
def get_phone(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> KidPhoneOut:
    return _run(db, lambda: view.phone_out(db, access, utcnow()))


@router.put("/kids/{kid_id}/phone/messages", response_model=KidPhoneOut)
def put_messages(
    body: PhoneMessagesUpdate, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> KidPhoneOut:
    """Acordul unui tutore pentru verificarea mesajelor; oprită la început."""
    now = utcnow()
    _run(db, lambda: messages.set_enabled(db, access, body, now))
    return _run(db, lambda: view.phone_out(db, access, now))
