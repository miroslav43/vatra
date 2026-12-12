"""Dispozitivele unui om: unul nou la intrare, lista lor și deconectarea celor pierdute. Apelantul face commit."""

from __future__ import annotations

import logging
import unicodedata
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.api.auth import issue_device_token
from app.contracts_accounts import LABEL_MAX_LENGTH, LoginKind, MyDeviceOut
from app.db import Device, new_id
from app.db_accounts import AccountDevice
from app.family import errors

log = logging.getLogger("vatra.accounts.devices")

DEFAULT_LABELS = {
    LoginKind.PHONE: "Telefon",
    LoginKind.TV: "Televizor",
    LoginKind.BROWSER: "Browser",
    LoginKind.WEB: "Pagina web",
}

_NOT_FOUND = "Nu am găsit acest dispozitiv."
_CURRENT = "Acesta e dispozitivul pe care îl folosești acum. Pentru el, apasă „Ieși din cont”."


def clean_label(raw: str | None, kind: LoginKind) -> str:
    text = "".join(" " if unicodedata.category(char) == "Cc" else char for char in raw or "").strip()
    return text[:LABEL_MAX_LENGTH] or DEFAULT_LABELS[kind]


def open_device(db: Session, member_id: str, kind: LoginKind, label: str, now: datetime) -> tuple[str, Device]:
    """Un dispozitiv nou al unui adult; întoarce și tokenul, care pleacă o singură dată."""
    token, token_hash = issue_device_token()
    device = Device(id=new_id("dev"), member_id=member_id, token_hash=token_hash, created_at=now, last_seen_at=now)
    db.add(device)
    db.flush()
    db.add(AccountDevice(device_id=device.id, kind=kind.value, label=label))
    db.flush()
    log.info("accounts.device_opened member_id=%s device_id=%s kind=%s", member_id, device.id, kind.value)
    return token, device


def list_mine(db: Session, current: Device) -> list[MyDeviceOut]:
    rows = db.execute(
        select(Device, AccountDevice)
        .outerjoin(AccountDevice, AccountDevice.device_id == Device.id)
        .where(Device.member_id == current.member_id, Device.revoked_at.is_(None))
        .order_by(Device.created_at.desc(), Device.id)
    )
    return [
        MyDeviceOut(
            id=device.id,
            kind=LoginKind(row.kind) if row else LoginKind.PHONE,
            label=row.label if row else DEFAULT_LABELS[LoginKind.PHONE],
            current=device.id == current.id,
            last_seen_at=device.last_seen_at,
            created_at=device.created_at,
        )
        for device, row in rows
    ]


def disconnect(db: Session, current: Device, device_id: str, now: datetime) -> None:
    device = db.get(Device, device_id)
    if device is None or device.member_id != current.member_id or device.revoked_at is not None:
        raise errors.not_found(_NOT_FOUND)
    if device.id == current.id:
        raise errors.conflict(_CURRENT)
    device.revoked_at = now
    device.push_token = None
    db.flush()
    log.info("accounts.device_disconnected device_id=%s by_device=%s", device.id, current.id)


def disconnect_others(db: Session, member_id: str, keep_id: str, now: datetime) -> int:
    """„Deconectează celelalte dispozitive”: un telefon pierdut nu mai vede nimic."""
    result = db.execute(
        update(Device)
        .where(Device.member_id == member_id, Device.id != keep_id, Device.revoked_at.is_(None))
        .values(revoked_at=now, push_token=None)
    )
    log.info("accounts.others_disconnected member_id=%s count=%d", member_id, result.rowcount or 0)
    return result.rowcount or 0
