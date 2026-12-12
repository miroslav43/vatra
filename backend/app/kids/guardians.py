"""„Copiii mei”: cine e tutore, cardul fiecărui copil, setările, dispozitivele și ștergerea zonei.

Accesul îl dă rândul din `kid_guardians`, nu rolul. Primul tutore e cel care adaugă un copil nou sau cel
mai vechi ADULT al familiei, care preia un minor fără tutore. Schimbările de tutori se fac cu rândul
copilului blocat, ca două cereri simultane să nu dea doi „primi tutori” și să nu scoată ultimul tutore.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session

from app.contracts import PersonRef, Role
from app.contracts_agent import AgentActionKind
from app.contracts_kids import (
    KidClaim,
    KidCreate,
    KidDeviceKind,
    KidOut,
    KidRequestState,
    KidSettingsUpdate,
    KidsResponse,
)
from app.db import Member, SupportLink, new_id
from app.db_accounts import Account
from app.db_agent import KidAgentAction, KidAgentSettings, KidParentProfile, KidProfileCompare
from app.db_kids import (
    KidAlert,
    KidApproval,
    KidDevice,
    KidEvent,
    KidGuardian,
    KidGuardianOffer,
    KidProfile,
    KidRequest,
    KidSettings,
    KidThemeNotify,
    KidTierAdvice,
    PairCode,
)
from app.db_phone import KidApp, KidAppUsage, KidMessageAlert, KidPhoneSettings, KidPhoneState
from app.family import errors
from app.family.membership import clean_name
from app.family.push import FamilyPush, notify_members
from app.kids import advice_store, guardian_offers, pause, usage
from app.kids import devices as kid_devices
from app.kids.access import KidAccess, guardian_ids, lock_guardians, lock_kid
from app.kids.agent import ledger
from app.kids.agent import settings as agent_settings
from app.kids.pin import hash_pin
from app.kids.push import forget_pushes

log = logging.getLogger(__name__)

_ONLY_ADULTS = "Doar un adult al familiei poate avea grijă de zona unui copil."
_NOT_FOUND = "Nu am găsit acest copil în familia ta."
_NOT_OLDEST = "Doar adultul care a creat familia poate porni zona copilului. El te poate adăuga apoi ca tutore."
_HAS_GUARDIAN = "Copilul are deja un tutore. Cere-i lui să te adauge."
_EMPTY_NAME = "Scrie numele copilului."
_NOT_GUARDIAN = "Omul acesta nu este tutore al copilului."
_LAST_GUARDIAN = "Ești ultimul tutore. Dacă nu mai vrei zona copilului, o poți șterge."
_ZONE_GONE = "Zona copilului a fost ștearsă între timp."

# Tot ce ține de zona copilului, în afară de membru și de rândurile din `devices`.
# Orice tabel nou cu `kid_id` intră aici.
_KID_TABLES = (
    KidMessageAlert, KidAppUsage, KidPhoneState, KidApp, KidPhoneSettings,
    KidProfileCompare, KidAgentAction, KidParentProfile, KidAgentSettings,
    KidEvent, KidAlert, KidProfile, KidTierAdvice, KidRequest, KidApproval, PairCode, KidDevice,
    KidGuardianOffer, KidThemeNotify, KidGuardian, KidSettings,
)


# ------------------------------------------------------------- „Copiii mei”


def list_kids(db: Session, caller: Member, now: datetime) -> KidsResponse:
    """Copiii cărora le sunt tutore, propunerile primite și minorii fără tutore (îi preia cel mai vechi adult)."""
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
    has_guardian = select(KidGuardian.kid_id).where(KidGuardian.kid_id == Member.id).exists()
    minors = db.scalars(
        select(Member)
        .where(Member.family_id == caller.family_id, Member.is_minor.is_(True), ~has_guardian)
        .order_by(Member.created_at, Member.id)
    )
    free = [_person(minor) for minor in minors]
    oldest = _oldest_adult(db, caller.family_id) if free else None
    mine = oldest is not None and oldest.id == caller.id
    return KidsResponse(
        kids=kids,
        claimable=free if mine else [],
        unclaimed=[] if mine else free,
        claims_by=oldest.display_name if oldest is not None and not mine else None,
        offers=guardian_offers.for_member(db, caller),
    )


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
        devices=kid_devices.devices_out(db, kid.id, now),
        account_username=db.scalar(select(Account.username).where(Account.member_id == kid.id)),
        has_helpers=_has_helpers(db, kid.id),
        pending_guardians=guardian_offers.pending(db, kid.id),
        tier_advice=advice_store.open_advice(db, kid.id),
        agent_enabled=agent_settings.working(db, kid.id) is not None,
        unseen_actions=ledger.unseen(db, kid.id),
    )


# ------------------------------------------------------------- tutorii


def create_kid(db: Session, caller: Member, body: KidCreate, now: datetime) -> tuple[Member, KidSettings]:
    """Un membru nou, cu zona pornită și fără dispozitive. Cine îl adaugă îi devine tutore."""
    _require_adult(caller)
    name = _kid_name(body.display_name)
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
    kid = lock_kid(db, kid_id)
    if kid is None or kid.family_id != caller.family_id or not kid.is_minor:
        raise errors.not_found(_NOT_FOUND)
    oldest = _oldest_adult(db, caller.family_id)
    if oldest is None or oldest.id != caller.id:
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


def remove_guardian(db: Session, access: KidAccess, member_id: str, now: datetime) -> None:
    """Scoate un tutore (și pe mine însumi) sau retrage o propunere; ultimul tutore nu se poate scoate."""
    current = lock_guardians(db, access)
    if member_id not in current:
        if guardian_offers.withdraw(db, access.kid.id, member_id):
            return
        raise errors.not_found(_NOT_GUARDIAN)
    if len(current) == 1:
        raise errors.conflict(_LAST_GUARDIAN)
    for table in (KidGuardian, KidThemeNotify):   # fără drept de tutore, nici notificarea temelor grele
        db.execute(delete(table).where(table.kid_id == access.kid.id, table.guardian_id == member_id))
    guardian_offers.forget_made_by(db, access.kid.id, member_id)
    others = [guardian for guardian in current if guardian != access.caller.id]
    notify_members(db, others, FamilyPush.KID_GUARDIANS, now)
    log.info("kids.guardian_removed kid_id=%s member_id=%s by=%s", access.kid.id, member_id, access.caller.id)


# ------------------------------------------------- setările și dispozitivele


def update_settings(db: Session, access: KidAccess, body: KidSettingsUpdate, now: datetime) -> None:
    """Doar câmpurile trimise se schimbă; `no_limit` scoate limita, chiar dacă vine și o limită."""
    kid_id, caller = access.kid.id, access.caller.id
    name = _kid_name(body.display_name) if body.display_name is not None else None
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
    if body.clear_pin:
        settings.pin_hash = None
    elif pin_hash is not None:
        settings.pin_hash = pin_hash
        pause.pin_changed(kid_id)
    if name is not None:
        access.kid.display_name = name
    settings.updated_at = now
    db.flush()
    log.info("kids.settings_updated kid_id=%s by=%s", kid_id, caller)


def delete_zone(db: Session, access: KidAccess, now: datetime) -> None:
    """Șterge toate rândurile copilului, contul lui și deconectează TV-ul și extensia.

    Un copil adăugat de aici dispare cu totul, iar telefonul lui iese din familie. Un minor intrat cu o invitație
    veche rămâne în familie pe telefonul lui, ca înainte de zonă.
    """
    current = lock_guardians(db, access)
    kid_id, created_here = access.kid.id, access.settings.created_here
    paired = db.scalars(
        select(KidDevice.device_id).where(
            KidDevice.kid_id == kid_id, KidDevice.kind != KidDeviceKind.PHONE.value
        )
    ).all()
    kid_devices.revoke(db, paired, now)
    forget_pushes(db, kid_id)
    notify_members(db, [item for item in current if item != access.caller.id], FamilyPush.KID_GONE, now)
    db.execute(delete(Account).where(Account.member_id == kid_id))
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


def _oldest_adult(db: Session, family_id: str) -> Member | None:
    """De obicei, cel care a creat familia."""
    return db.scalar(
        select(Member)
        .where(Member.family_id == family_id, Member.role == Role.ADULT.value)
        .order_by(Member.created_at, Member.id)
        .limit(1)
    )


def _has_helpers(db: Session, kid_id: str) -> bool:
    link = select(SupportLink.helper_id).where(SupportLink.supported_id == kid_id, SupportLink.active.is_(True))
    return db.scalar(link.limit(1)) is not None


def _kid_name(raw: str) -> str:
    name = clean_name(raw)
    if not name:
        raise errors.invalid(_EMPTY_NAME)
    return name
