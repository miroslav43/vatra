"""„Copiii mei”: cine e tutore, cardul fiecărui copil, setările, dispozitivele și ștergerea zonei.

Accesul îl dă rândul din `kid_guardians`, nu rolul. Primul tutore e cel care adaugă un copil nou sau cel
mai vechi ADULT al familiei, care preia un minor fără tutore. Schimbările de tutori se fac cu rândul
copilului blocat, ca două cereri simultane să nu dea doi „primi tutori” și să nu scoată ultimul tutore.
"""

from __future__ import annotations

import logging
import unicodedata
from datetime import datetime, timedelta

from sqlalchemy import and_, delete, func, or_, select, update
from sqlalchemy.orm import Session

from app.contracts import PersonRef, Role
from app.contracts_agent import AgentActionKind
from app.contracts_kids import (
    GUARDIAN_CONSENT_VERSION,
    KidClaim,
    KidCreate,
    KidDeviceKind,
    KidDeviceOut,
    KidOut,
    KidRequestState,
    KidSettingsUpdate,
    KidsResponse,
)
from app.db import Device, Member, new_id
from app.db_agent import KidAgentAction, KidAgentSettings, KidParentProfile, KidProfileCompare
from app.db_kids import (
    KidAlert,
    KidApproval,
    KidDevice,
    KidEvent,
    KidGuardian,
    KidProfile,
    KidRequest,
    KidSettings,
    KidTierAdvice,
    PairCode,
)
from app.db_phone import KidApp, KidAppUsage, KidMessageAlert, KidPhoneSettings, KidPhoneState
from app.family import errors
from app.kids import advice_store, usage
from app.kids.access import KidAccess, guardian_ids
from app.kids.agent import ledger
from app.kids.agent import settings as agent_settings
from app.kids.pin import hash_pin
from app.kids.push import forget_pushes

log = logging.getLogger(__name__)

SILENT_AFTER = timedelta(days=2)
PHONE_LABEL = "Telefonul copilului"

_ONLY_ADULTS = "Doar un adult al familiei poate avea grijă de zona unui copil."
_NOT_FOUND = "Nu am găsit acest copil în familia ta."
_NOT_OLDEST = "Doar adultul care a creat familia poate porni zona copilului. El te poate adăuga apoi ca tutore."
_HAS_GUARDIAN = "Copilul are deja un tutore. Cere-i lui să te adauge."
_BAD_NAME = "Numele nu poate conține tab, rând nou sau alte caractere ascunse. Scrie-l din nou."
_NO_ADULT = "Nu am găsit acest adult în familia ta."
_ADULTS_AS_GUARDIANS = "Doar un adult al familiei poate fi tutore."
_NOT_GUARDIAN = "Omul acesta nu este tutore al copilului."
_NO_LONGER_GUARDIAN = "Nu mai ești tutore al acestui copil."
_LAST_GUARDIAN = "Ești ultimul tutore. Dacă nu mai vrei zona copilului, o poți șterge."
_ZONE_GONE = "Zona copilului a fost ștearsă între timp."
_NO_DEVICE = "Nu am găsit acest dispozitiv."
_PHONE = "Telefonul copilului nu se deconectează de aici. Se iese din cont de pe telefon."

# Tot ce ține de zona copilului, în afară de membru și de rândurile din `devices`. Orice tabel nou cu `kid_id` intră aici.
_KID_TABLES = (
    KidMessageAlert, KidAppUsage, KidPhoneState, KidApp, KidPhoneSettings,
    KidProfileCompare, KidAgentAction, KidParentProfile, KidAgentSettings,
    KidEvent, KidAlert, KidProfile, KidTierAdvice, KidRequest, KidApproval, PairCode, KidDevice,
    KidGuardian, KidSettings,
)


# ------------------------------------------------------------- „Copiii mei”


def list_kids(db: Session, caller: Member, now: datetime) -> KidsResponse:
    """Copiii cărora le sunt tutore și, doar pentru cel mai vechi adult, minorii fără tutore."""
    if caller.role != Role.ADULT.value:
        return KidsResponse(kids=[], claimable=[])
    rows = db.execute(
        select(Member, KidSettings)
        .join(KidSettings, KidSettings.kid_id == Member.id)
        .join(KidGuardian, KidGuardian.kid_id == Member.id)
        .where(
            KidGuardian.guardian_id == caller.id,
            Member.family_id == caller.family_id,
            Member.is_minor.is_(True),
        )
        .order_by(Member.created_at, Member.id)
    )
    kids = [kid_out(db, kid, settings, now) for kid, settings in rows.all()]
    claimable: list[PersonRef] = []
    if _is_oldest_adult(db, caller):
        has_guardian = select(KidGuardian.kid_id).where(KidGuardian.kid_id == Member.id).exists()
        minors = db.scalars(
            select(Member)
            .where(Member.family_id == caller.family_id, Member.is_minor.is_(True), ~has_guardian)
            .order_by(Member.created_at, Member.id)
        )
        claimable = [_person(minor) for minor in minors]
    return KidsResponse(kids=kids, claimable=claimable)


def kid_out(db: Session, kid: Member, settings: KidSettings, now: datetime) -> KidOut:
    guardians = db.scalars(
        select(Member)
        .join(KidGuardian, KidGuardian.guardian_id == Member.id)
        .where(KidGuardian.kid_id == kid.id)
        .order_by(KidGuardian.created_at, Member.id)
    )
    return KidOut(
        id=kid.id,
        display_name=kid.display_name,
        tier=settings.tier,
        daily_minutes=settings.daily_minutes,
        minutes_today=usage.minutes_today(db, kid, now),
        has_pin=settings.pin_hash is not None,
        notice_seen=KidAccess(kid=kid, settings=settings, caller=kid).notice_seen,
        open_requests=db.scalar(
            select(func.count(KidRequest.id)).where(
                KidRequest.kid_id == kid.id, KidRequest.state == KidRequestState.OPEN.value
            )
        )
        or 0,
        unseen_alerts=db.scalar(
            select(func.count(KidAlert.id)).where(KidAlert.kid_id == kid.id, KidAlert.seen_at.is_(None))
        )
        or 0,
        guardians=[_person(guardian) for guardian in guardians],
        devices=_devices(db, kid.id, now),
        tier_advice=advice_store.open_advice(db, kid.id),
        agent_enabled=agent_settings.working(db, kid.id) is not None,
        unseen_actions=ledger.unseen(db, kid.id),
    )


def _devices(db: Session, kid_id: str, now: datetime) -> list[KidDeviceOut]:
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


# ------------------------------------------------------------- tutorii


def create_kid(db: Session, caller: Member, body: KidCreate, now: datetime) -> tuple[Member, KidSettings]:
    """Un copil fără telefon: membru nou, fără dispozitive. Cine îl adaugă îi devine tutore."""
    _require_adult(caller)
    name = body.display_name.strip()
    if not name or any(unicodedata.category(char) == "Cc" for char in name):
        raise errors.invalid(_BAD_NAME)
    kid = Member(
        id=new_id("mem"),
        family_id=caller.family_id,
        display_name=name,
        role=Role.MINOR.value,
        is_minor=True,
        created_at=now,
    )
    db.add(kid)
    db.flush()
    settings = KidSettings(kid_id=kid.id, tier=body.tier, created_here=True, updated_at=now)
    db.add_all([settings, _guardian_row(kid.id, caller.id, body.consent_version, now)])
    db.flush()
    log.info("kids.created kid_id=%s by=%s", kid.id, caller.id)
    return kid, settings


def claim_kid(
    db: Session, caller: Member, kid_id: str, body: KidClaim, now: datetime
) -> tuple[Member, KidSettings]:
    """Preia un minor fără tutore; din două preluări simultane, a doua primește 409."""
    _require_adult(caller)
    kid = _lock_kid(db, kid_id)
    if kid is None or kid.family_id != caller.family_id or not kid.is_minor:
        raise errors.not_found(_NOT_FOUND)
    if not _is_oldest_adult(db, caller):
        raise errors.forbidden(_NOT_OLDEST)
    if guardian_ids(db, kid.id):
        raise errors.conflict(_HAS_GUARDIAN)
    settings = db.get(KidSettings, kid.id)
    if settings is None:
        settings = KidSettings(kid_id=kid.id, created_here=False)
        db.add(settings)
    settings.tier = body.tier
    settings.updated_at = now
    db.add(_guardian_row(kid.id, caller.id, body.consent_version, now))
    db.flush()
    log.info("kids.claimed kid_id=%s by=%s", kid.id, caller.id)
    return kid, settings


def add_guardian(db: Session, access: KidAccess, member_id: str, now: datetime) -> None:
    """Un tutore adaugă alt adult al familiei; dacă e deja tutore, nu se schimbă nimic."""
    current = _lock_guardians(db, access)
    member = db.get(Member, member_id)
    if member is None or member.family_id != access.kid.family_id:
        raise errors.not_found(_NO_ADULT)
    if member.role != Role.ADULT.value:
        raise errors.invalid(_ADULTS_AS_GUARDIANS)
    if member.id in current:
        return
    db.add(_guardian_row(access.kid.id, member.id, GUARDIAN_CONSENT_VERSION, now))
    db.flush()
    log.info("kids.guardian_added kid_id=%s member_id=%s by=%s", access.kid.id, member.id, access.caller.id)


def remove_guardian(db: Session, access: KidAccess, member_id: str) -> None:
    """Scoate un tutore (și pe mine însumi); ultimul nu se poate scoate."""
    current = _lock_guardians(db, access)
    if member_id not in current:
        raise errors.not_found(_NOT_GUARDIAN)
    if len(current) == 1:
        raise errors.conflict(_LAST_GUARDIAN)
    db.execute(
        delete(KidGuardian).where(KidGuardian.kid_id == access.kid.id, KidGuardian.guardian_id == member_id)
    )
    log.info("kids.guardian_removed kid_id=%s member_id=%s by=%s", access.kid.id, member_id, access.caller.id)


# ------------------------------------------------- setările și dispozitivele


def update_settings(db: Session, access: KidAccess, body: KidSettingsUpdate, now: datetime) -> None:
    """Doar câmpurile trimise se schimbă; `no_limit` scoate limita, chiar dacă vine și o limită."""
    kid_id, caller = access.kid.id, access.caller.id
    pin_hash = hash_pin(body.pin) if body.pin is not None else None      # lent: înainte de blocare
    # Citite din nou, blocate, ca la agent: altfel schimbarea lui de chiar acum s-ar pierde sau ne-am bloca reciproc.
    settings = db.scalar(
        select(KidSettings)
        .where(KidSettings.kid_id == kid_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    if settings is None:
        raise errors.not_found(_ZONE_GONE)
    if body.tier is not None:
        settings.tier = body.tier
        ledger.replace_value(db, kid_id, AgentActionKind.TIER, caller, now)
    if body.no_limit or body.daily_minutes is not None:
        ledger.replace_value(db, kid_id, AgentActionKind.MINUTES, caller, now)
        agent_settings.minutes_chosen(db, kid_id, now)
    if body.no_limit:
        settings.daily_minutes = None
    elif body.daily_minutes is not None:
        settings.daily_minutes = body.daily_minutes
    if pin_hash is not None:
        settings.pin_hash = pin_hash
    settings.updated_at = now
    db.flush()
    log.info("kids.settings_updated kid_id=%s by=%s", kid_id, caller)


def disconnect_device(db: Session, access: KidAccess, device_id: str, now: datetime) -> None:
    """Revocă tokenul TV-ului sau al extensiei; eticheta rămâne pentru istoric."""
    device = db.get(Device, device_id)
    if device is None or device.member_id != access.kid.id:
        raise errors.not_found(_NO_DEVICE)
    kid_device = db.get(KidDevice, device.id)
    if kid_device is None or kid_device.kind == KidDeviceKind.PHONE.value:
        raise errors.conflict(_PHONE)
    _revoke(db, [device.id], now)
    kid_device.removed_at = None
    kid_device.uninstall_hash = None   # semnul că a scos-o tutorele: nu mai apare nici ca „dezinstalată”
    kid_device.paused_until = None
    db.flush()
    log.info("kids.device_disconnected kid_id=%s device_id=%s by=%s", access.kid.id, device.id, access.caller.id)


def delete_zone(db: Session, access: KidAccess, now: datetime) -> None:
    """Șterge toate rândurile copilului și deconectează TV-ul și extensia.

    Un copil adăugat de aici dispare cu totul; un minor cu telefon rămâne în familie, ca înainte.
    """
    _lock_guardians(db, access)
    kid_id, created_here = access.kid.id, access.settings.created_here
    paired = db.scalars(
        select(KidDevice.device_id).where(
            KidDevice.kid_id == kid_id, KidDevice.kind != KidDeviceKind.PHONE.value
        )
    ).all()
    _revoke(db, paired, now)
    forget_pushes(db, kid_id)
    for table in _KID_TABLES:
        db.execute(delete(table).where(table.kid_id == kid_id))
    if created_here:
        db.execute(delete(Member).where(Member.id == kid_id))
    log.info(
        "kids.zone_deleted kid_id=%s by=%s devices=%d member_deleted=%s",
        kid_id,
        access.caller.id,
        len(paired),
        created_here,
    )


# ----------------------------------------------------------------- ajutoare


def _person(member: Member) -> PersonRef:
    return PersonRef(id=member.id, display_name=member.display_name)


def _guardian_row(kid_id: str, guardian_id: str, consent_version: int, now: datetime) -> KidGuardian:
    return KidGuardian(
        kid_id=kid_id, guardian_id=guardian_id, consent_version=consent_version, created_at=now
    )


def _require_adult(caller: Member) -> None:
    if caller.role != Role.ADULT.value:
        raise errors.forbidden(_ONLY_ADULTS)


def _is_oldest_adult(db: Session, member: Member) -> bool:
    oldest = db.scalar(
        select(Member.id)
        .where(Member.family_id == member.family_id, Member.role == Role.ADULT.value)
        .order_by(Member.created_at, Member.id)
        .limit(1)
    )
    return oldest == member.id


def _lock_kid(db: Session, kid_id: str) -> Member | None:
    """Blochează rândul copilului până la commit, fără să oprească inserările care doar îl referă."""
    return db.scalar(select(Member).where(Member.id == kid_id).with_for_update(key_share=True))


def _lock_guardians(db: Session, access: KidAccess) -> tuple[str, ...]:
    """Tutorii de acum, cu copilul blocat; cine a fost scos între timp primește 403."""
    _lock_kid(db, access.kid.id)
    current = guardian_ids(db, access.kid.id)
    if access.caller.id not in current:
        raise errors.forbidden(_NO_LONGER_GUARDIAN)
    return current


def _revoke(db: Session, device_ids: list[str], now: datetime) -> None:
    if device_ids:
        db.execute(
            update(Device)
            .where(Device.id.in_(device_ids), Device.revoked_at.is_(None))
            .values(revoked_at=now, push_token=None)
        )
