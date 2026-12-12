"""Cine are voie unde: tutorele pe copilul lui, copilul pe zona lui. Verificat la fiecare cerere."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from zoneinfo import ZoneInfo

from fastapi import Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api.auth import current_device, current_member
from app.contracts import Role
from app.contracts_kids import NOTICE_VERSION
from app.db import DEFAULT_TIME_ZONE, Device, Family, Member, get_db
from app.family import errors
from app.db_kids import KidDevice, KidGuardian, KidSettings

_NOT_FOUND = "Nu am găsit acest copil în familia ta."
_NOT_GUARDIAN = "Doar un tutore al copilului poate vedea și schimba asta."
_NOT_KID = "Asta e doar pentru dispozitivul unui copil."
_NO_ZONE = "Un părinte trebuie să pornească întâi zona copilului, din „Copiii mei”."
_NO_LONGER_GUARDIAN = "Nu mai ești tutore al acestui copil."
_NOTICE_FIRST = "Copilul trebuie să vadă întâi informarea."


@dataclass(frozen=True)
class KidAccess:
    """Ce primește o rută după verificare: copilul, setările lui și cine întreabă."""

    kid: Member
    settings: KidSettings
    caller: Member                     # tutorele sau copilul însuși
    device: Device | None = None       # doar la /me/kid/*
    kid_device: KidDevice | None = None

    @property
    def notice_seen(self) -> bool:
        return (self.settings.notice_version or 0) >= NOTICE_VERSION


def guardian_access(
    kid_id: str,
    caller: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> KidAccess:
    """Dependență pentru `/kids/{kid_id}/*`: 404 din altă familie sau non-minor, 403 fără drept de tutore."""
    kid = db.get(Member, kid_id)
    if kid is None or kid.family_id != caller.family_id or not kid.is_minor:
        raise HTTPException(status.HTTP_404_NOT_FOUND, _NOT_FOUND)
    if caller.role != Role.ADULT.value or db.get(KidGuardian, (kid.id, caller.id)) is None:
        raise HTTPException(status.HTTP_403_FORBIDDEN, _NOT_GUARDIAN)
    settings = db.get(KidSettings, kid.id)
    if settings is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, _NOT_FOUND)
    return KidAccess(kid=kid, settings=settings, caller=caller)


def kid_access(
    device: Device = Depends(current_device),
    db: Session = Depends(get_db),
) -> KidAccess:
    """Dependență pentru `/me/kid/*`: 403 dacă nu e copil, 409 dacă zona nu e pornită de un tutore."""
    kid = db.get(Member, device.member_id)
    if kid is None or not kid.is_minor:
        raise HTTPException(status.HTTP_403_FORBIDDEN, _NOT_KID)
    settings = db.get(KidSettings, kid.id)
    if settings is None:
        raise HTTPException(status.HTTP_409_CONFLICT, _NO_ZONE)
    return KidAccess(
        kid=kid, settings=settings, caller=kid, device=device, kid_device=db.get(KidDevice, device.id)
    )


def require_notice(access: KidAccess) -> None:
    """Nicio urmă despre copil înainte ca el să fi văzut informarea."""
    if not access.notice_seen:
        raise HTTPException(status.HTTP_409_CONFLICT, _NOTICE_FIRST)


def still_open(db: Session, access: KidAccess) -> bool:
    """După partea lentă (modelul, YouTube) și înainte de salvare: zona, informarea și dispozitivul mai sunt?

    Între timp un tutore poate șterge zona. Rândul copilului rămâne blocat pentru ștergere până la commit, iar
    ștergerea ia întâi același rând (`FOR UPDATE`), deci nimic nu se scrie după ea.
    """
    db.execute(select(Member.id).where(Member.id == access.kid.id).with_for_update(read=True))
    notice = db.scalar(select(KidSettings.notice_version).where(KidSettings.kid_id == access.kid.id))
    if (notice or 0) < NOTICE_VERSION:
        return False
    if access.device is None:
        return True
    return db.scalar(select(Device.revoked_at).where(Device.id == access.device.id)) is None


def guardian_ids(db: Session, kid_id: str) -> tuple[str, ...]:
    return tuple(db.scalars(select(KidGuardian.guardian_id).where(KidGuardian.kid_id == kid_id)))


def guardian_names(db: Session, kid_id: str) -> list[str]:
    return list(
        db.scalars(
            select(Member.display_name)
            .join(KidGuardian, KidGuardian.guardian_id == Member.id)
            .where(KidGuardian.kid_id == kid_id)
            .order_by(KidGuardian.created_at, Member.id)
        )
    )


def lock_kid(db: Session, kid_id: str) -> Member | None:
    """Blochează rândul copilului până la commit, fără să oprească inserările care doar îl referă."""
    return db.scalar(select(Member).where(Member.id == kid_id).with_for_update(key_share=True))


def lock_guardians(db: Session, access: KidAccess) -> tuple[str, ...]:
    """Tutorii de acum, cu copilul blocat; cine a fost scos între timp primește 403."""
    lock_kid(db, access.kid.id)
    current = guardian_ids(db, access.kid.id)
    if access.caller.id not in current:
        raise errors.forbidden(_NO_LONGER_GUARDIAN)
    return current


def family_zone(db: Session, kid: Member) -> ZoneInfo:
    """Fusul familiei: „azi” pentru limita de minute și pentru istoric."""
    family = db.get(Family, kid.family_id)
    try:
        return ZoneInfo(family.time_zone if family else DEFAULT_TIME_ZONE)
    except (KeyError, ValueError):
        return ZoneInfo(DEFAULT_TIME_ZONE)


def day_start(now: datetime, zone: ZoneInfo) -> datetime:
    """Miezul nopții de azi, în fusul familiei."""
    return now.astimezone(zone).replace(hour=0, minute=0, second=0, microsecond=0)
