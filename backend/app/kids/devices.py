"""Dispozitivele copilului: lista lor, scoaterea de către tutore și ieșirea cu PIN de pe telefon. Fără commit."""

from __future__ import annotations

import logging
from collections.abc import Sequence
from datetime import datetime, timedelta

from sqlalchemy import and_, or_, select, update
from sqlalchemy.orm import Session

from app.contracts_kids import KidDeviceKind, KidDeviceOut
from app.db import Device, Member
from app.db_kids import KidDevice, KidSettings
from app.family import errors
from app.kids import pause
from app.kids.access import KidAccess
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.devices")

SILENT_AFTER = timedelta(days=2)
PHONE_LABEL = "Telefonul"
_NOT_PHONE = (KidDeviceKind.TV.value, KidDeviceKind.BROWSER.value)

_NO_DEVICE = "Nu am găsit acest dispozitiv."
_ONLY_PHONE = "De aici se iese doar de pe telefon."
PHONE_NEEDS_PIN = (
    "De pe telefonul unui copil se iese din cont doar cu PIN-ul părintelui. Îl poate deconecta și un tutore, din "
    "„Copiii mei”."
)


def devices_out(db: Session, kid_id: str, now: datetime) -> list[KidDeviceOut]:
    """Dispozitivele conectate și extensiile dezinstalate; un telefon fără etichetă e tot PHONE.

    Deconectat de tutore = revocat și fără `uninstall_hash`: nu mai apare, nici dacă e dezinstalat după.
    """
    uninstalled = and_(KidDevice.removed_at.is_not(None), KidDevice.uninstall_hash.is_not(None))
    rows = db.execute(
        select(Device, KidDevice)
        .outerjoin(KidDevice, KidDevice.device_id == Device.id)
        .where(Device.member_id == kid_id, or_(Device.revoked_at.is_(None), uninstalled))
        .order_by(Device.created_at, Device.id)
    )
    result: list[KidDeviceOut] = []
    for device, kid_device in rows:
        removed = kid_device is not None and kid_device.removed_at is not None
        seen = device.last_seen_at or device.created_at
        result.append(
            KidDeviceOut(
                id=device.id,
                kind=KidDeviceKind(kid_device.kind) if kid_device else KidDeviceKind.PHONE,
                label=kid_device.label if kid_device else PHONE_LABEL,
                last_seen_at=device.last_seen_at,
                removed=removed,
                silent=not removed and now - seen > SILENT_AFTER,
            )
        )
    return result


def without_phone(db: Session, family_id: str) -> set[str]:
    """Minorii care nu sunt pe niciun telefon: un TV sau un browser nu se poate suna."""
    on_phone = (
        select(Device.id)
        .outerjoin(KidDevice, KidDevice.device_id == Device.id)
        .where(
            Device.member_id == Member.id,
            Device.revoked_at.is_(None),
            or_(KidDevice.kind.is_(None), KidDevice.kind.not_in(_NOT_PHONE)),
        )
        .exists()
    )
    return set(
        db.scalars(select(Member.id).where(Member.family_id == family_id, Member.is_minor.is_(True), ~on_phone))
    )


def is_zone_phone(db: Session, device: Device) -> bool:
    """Telefonul unui copil cu zona pornită: de pe el nu se iese din cont fără PIN."""
    if db.get(KidSettings, device.member_id) is None:
        return False
    kid_device = db.get(KidDevice, device.id)
    return kid_device is None or kid_device.kind == KidDeviceKind.PHONE.value


def disconnect(db: Session, access: KidAccess, device_id: str, now: datetime) -> None:
    """Revocă tokenul unui dispozitiv, și al telefonului; eticheta rămâne pentru istoric. Ceilalți tutori află."""
    device = db.get(Device, device_id)
    if device is None or device.member_id != access.kid.id:
        raise errors.not_found(_NO_DEVICE)
    was_active = device.revoked_at is None
    revoke(db, [device.id], now)
    _forget(db, [device.id])
    if was_active:
        notify_guardians(db, access.kid.id, KidPush.KID_REMOVED, now, skip=access.caller.id)
    log.info("kids.device_disconnected kid_id=%s device_id=%s by=%s", access.kid.id, device.id, access.caller.id)


def disconnect_all(db: Session, access: KidAccess, now: datetime) -> None:
    """La schimbarea parolei: orice dispozitiv al copilului intră din nou, cu parola nouă sau cu un cod."""
    active = db.scalars(
        select(Device.id).where(Device.member_id == access.kid.id, Device.revoked_at.is_(None))
    ).all()
    if not active:
        return
    revoke(db, active, now)
    _forget(db, active)
    notify_guardians(db, access.kid.id, KidPush.KID_REMOVED, now, skip=access.caller.id)
    log.info("kids.devices_disconnected kid_id=%s by=%s count=%d", access.kid.id, access.caller.id, len(active))


def logout_phone(db: Session, access: KidAccess, pin: str, now: datetime) -> None:
    """„Ieși din cont” de pe telefonul copilului: cu PIN, iar tutorii află."""
    assert access.device is not None
    if not is_zone_phone(db, access.device):
        raise errors.conflict(_ONLY_PHONE)
    pause.check_pin(access, access.device.id, pin)
    revoke(db, [access.device.id], now)
    notify_guardians(db, access.kid.id, KidPush.KID_REMOVED, now)
    log.info("kids.phone_logged_out kid_id=%s device_id=%s", access.kid.id, access.device.id)


def revoke(db: Session, device_ids: Sequence[str], now: datetime) -> None:
    if device_ids:
        db.execute(
            update(Device)
            .where(Device.id.in_(device_ids), Device.revoked_at.is_(None))
            .values(revoked_at=now, push_token=None)
        )


def _forget(db: Session, device_ids: Sequence[str]) -> None:
    """Fără `uninstall_hash`: semnul că l-a scos tutorele, deci nu mai apare nici ca „dezinstalat”."""
    db.execute(
        update(KidDevice)
        .where(KidDevice.device_id.in_(device_ids))
        .values(removed_at=None, uninstall_hash=None, paused_until=None)
    )
