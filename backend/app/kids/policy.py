"""Ce primește dispozitivul copilului, informarea și linkul de dezinstalare al extensiei.

Linkul de dezinstalare: `/v1/kid-ext/removed?d=<device_id>.<semnătura>`, unde semnătura e HMAC-SHA256 cu
secretul serverului peste `uninstall-link:<device_id>` (`auth.hash_token`), verificată cu `compare_digest`.
Nu stă nicăieri în bază și diferă de `kid_devices.uninstall_hash`: din link nu se află tokenul, copilul sau
familia, iar cine ar vedea baza nu poate face linkuri. Singurul lucru pe care îl poate face linkul e să
scoată dispozitivul acela.
"""

from __future__ import annotations

import hmac
import logging
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.auth import hash_token
from app.config_kids import kids_settings
from app.contracts_kids import (
    NOTICE_VERSION,
    Decision,
    KidDeviceKind,
    KidPolicy,
    KidRequestState,
    TargetKind,
)
from app.db import Device
from app.db_kids import KidDevice, KidRequest
from app.family import errors
from app.kids import youtube
from app.kids.access import KidAccess, day_start, family_zone, guardian_names
from app.kids.decisions import load_rules
from app.kids.devices import PHONE_LABEL
from app.kids.pause import is_paused
from app.kids.push import KidPush, notify_guardians
from app.kids.usage import minutes_today

log = logging.getLogger("vatra.kids.policy")

REMOVED_PATH = "/v1/kid-ext/removed"
_LINK_LABEL = "uninstall-link:"
_OLD_NOTICE = "Informarea s-a schimbat între timp. Deschide din nou Vatra și citește-o pe cea nouă."


def ensure_device(db: Session, access: KidAccess, now: datetime) -> KidDevice:
    """TV-ul și extensia au rândul lor din conectare; fără el, e telefonul copilului, la prima cerere."""
    if access.kid_device is not None:
        return access.kid_device
    db.execute(
        insert(KidDevice)
        .values(
            device_id=access.device.id,
            kid_id=access.kid.id,
            kind=KidDeviceKind.PHONE.value,
            label=PHONE_LABEL,
            created_at=now,
        )
        .on_conflict_do_nothing(index_elements=[KidDevice.device_id])
    )
    return db.scalars(select(KidDevice).where(KidDevice.device_id == access.device.id)).one()


def open_targets(db: Session, kid_id: str) -> list[str]:
    """Țintele cu o cerere „Cer voie” fără răspuns."""
    return list(
        db.scalars(
            select(KidRequest.target)
            .where(KidRequest.kid_id == kid_id, KidRequest.state == KidRequestState.OPEN.value)
            .order_by(KidRequest.created_at.desc())
        )
    )


def build(db: Session, access: KidAccess, device: KidDevice, now: datetime) -> KidPolicy:
    kid, settings = access.kid, access.settings
    rules = load_rules(db, kid.id, settings.tier)
    videos = [(TargetKind.VIDEO, target) for target in rules.targets(TargetKind.VIDEO, Decision.ALLOW)]
    channels = [(TargetKind.CHANNEL, target) for target in rules.targets(TargetKind.CHANNEL, Decision.ALLOW)]
    items = youtube.items_out(db, [*videos, *channels], now)
    is_browser = device.kind == KidDeviceKind.BROWSER.value
    return KidPolicy(
        kid_id=kid.id,
        display_name=kid.display_name,
        tier=settings.tier,
        notice_version=NOTICE_VERSION,
        notice_seen=access.notice_seen,
        daily_minutes=settings.daily_minutes,
        minutes_today=minutes_today(db, kid, now),
        day_start=day_start(now, family_zone(db, kid)),
        has_pin=settings.pin_hash is not None,
        paused_until=device.paused_until if is_paused(device, now) else None,
        videos=[items[target] for target in videos],
        channels=[items[target] for target in channels],
        denied_videos=rules.targets(TargetKind.VIDEO, Decision.DENY),
        denied_channels=rules.targets(TargetKind.CHANNEL, Decision.DENY),
        sites_allowed=rules.targets(TargetKind.SITE, Decision.ALLOW),
        sites_denied=rules.targets(TargetKind.SITE, Decision.DENY),
        pending=open_targets(db, kid.id),
        guardians=guardian_names(db, kid.id),
        uninstall_url=uninstall_url(device.device_id) if is_browser else None,
    )


def accept_notice(db: Session, access: KidAccess, text_version: int, now: datetime) -> None:
    """„Am înțeles”: de aici încolo serverul primește evenimente. O versiune veche a textului: 409."""
    if text_version < NOTICE_VERSION:
        raise errors.conflict(_OLD_NOTICE)
    if access.notice_seen:
        return
    access.settings.notice_version = NOTICE_VERSION
    access.settings.notice_at = now
    db.flush()
    log.info("kids.notice_seen kid_id=%s device_id=%s", access.kid.id, access.device.id)


# ------------------------------------------------------------- dezinstalarea


def _signature(device_id: str) -> str:
    return hash_token(_LINK_LABEL + device_id)


def uninstall_url(device_id: str) -> str:
    return f"{kids_settings.public_base_url}{REMOVED_PATH}?d={device_id}.{_signature(device_id)}"


def mark_removed(db: Session, key: str, now: datetime) -> None:
    """Extensia a fost scoasă: dispozitivul se revocă și tutorii află, o singură dată. Cheie greșită: nimic.

    Dacă un tutore deconectase deja extensia, scoaterea ei nu mai e o veste.
    """
    device_id, _, signature = key.partition(".")
    if hmac.compare_digest(_signature(device_id).encode(), signature.encode()):
        device_removed(db, device_id, now)


def device_removed(db: Session, device_id: str, now: datetime) -> None:
    """Un TV sau o extensie iese din familie altfel decât prin tutore (dezinstalare, `/devices/logout`).

    Telefonul copilului nu intră aici: ieșirea lui o spune scutul.
    """
    kid_id = db.scalar(
        update(KidDevice)
        .where(
            KidDevice.device_id == device_id,
            KidDevice.kind != KidDeviceKind.PHONE.value,
            KidDevice.removed_at.is_(None),
        )
        .values(removed_at=now)
        .returning(KidDevice.kid_id)
    )
    if kid_id is None:
        return
    revoked = db.scalar(
        update(Device)
        .where(Device.id == device_id, Device.revoked_at.is_(None))
        .values(revoked_at=now, push_token=None)
        .returning(Device.id)
    )
    if revoked is not None:
        notify_guardians(db, kid_id, KidPush.KID_REMOVED, now)
    log.info("kids.device_removed kid_id=%s device_id=%s", kid_id, device_id)
