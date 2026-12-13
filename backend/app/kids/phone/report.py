"""Ce trimite telefonul copilului și ce primește înapoi: aplicațiile, minutele și permisiunile, apoi ce e oprit.

Raportul spune mereu totul, deci înlocuiește ce știam. Nimic nu se salvează înainte de informare sau în „Pauză pentru
adulți”. O aplicație nouă rămâne deschisă până o verifică `verify.py`; una de ajutor se ascunde pe loc, aici. În log
ajung doar id-uri și numere.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts_kids import KidRequestState
from app.contracts_phone import BlockedApp, InstalledApp, PhonePermissions, PhonePolicy, PhoneReport
from app.db import Device
from app.db_kids import KidDevice, KidRequest, KidSettings
from app.db_phone import APP_TITLE_LENGTH, KidApp, KidPhoneState
from app.family import errors
from app.kids.access import KidAccess, family_zone, require_notice, still_open
from app.kids.devices import SILENT_AFTER
from app.kids.pause import is_paused
from app.kids.phone import apps, catalog, messages, usage

log = logging.getLogger("vatra.kids.phone")

_CLOSED = "Zona copilului s-a schimbat între timp. Încearcă din nou."


def receive(db: Session, access: KidAccess, device: KidDevice, body: PhoneReport, now: datetime) -> None:
    require_notice(access)
    if is_paused(device, now):
        return
    if not still_open(db, access):
        raise errors.conflict(_CLOSED)
    kid_id = access.kid.id
    # Rapoartele aceluiași copil și verificarea aplicațiilor intră pe rând.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    _permissions(db, device, body.permissions, now)
    _installed(db, device, body.apps, now)
    today = now.astimezone(family_zone(db, access.kid)).date()
    saved = usage.save(db, kid_id, device.device_id, body.usage, today)
    log.info(
        "kids.phone_report kid_id=%s device_id=%s apps=%d usage=%d", kid_id, device.device_id, len(body.apps), saved
    )


def _permissions(db: Session, device: KidDevice, permissions: PhonePermissions, now: datetime) -> None:
    values = {"kid_id": device.kid_id, "reported_at": now, **permissions.model_dump()}
    db.execute(
        insert(KidPhoneState)
        .values(device_id=device.device_id, **values)
        .on_conflict_do_update(index_elements=[KidPhoneState.device_id], set_=values)
    )


def _installed(db: Session, device: KidDevice, reported: list[InstalledApp], now: datetime) -> None:
    """Ce lipsește a fost dezinstalat. Ce a aflat verificarea rămâne: o aplicație scoasă și pusă la loc nu e nouă."""
    kid_id = device.kid_id
    found = {
        app.package: {
            "kid_id": kid_id,
            "package": app.package,
            "title": catalog.clean(app.title)[:APP_TITLE_LENGTH] or app.package[:APP_TITLE_LENGTH],
            "system": app.system,
            "installed": True,
            "state": apps.NEW,
            "first_seen_at": now,
        }
        for app in reported
    }
    if found:
        statement = insert(KidApp).values(list(found.values()))
        new = statement.excluded
        db.execute(
            statement.on_conflict_do_update(
                index_elements=[KidApp.kid_id, KidApp.package],
                set_={"title": new.title, "system": new.system, "installed": True},
            )
        )
        apps.hide(db, kid_id, [name for name, app in found.items() if apps.is_help_app(name, app["title"])])
    if not _has_other_phone(db, device, now):
        db.execute(
            update(KidApp)
            .where(KidApp.kid_id == kid_id, KidApp.installed.is_(True), KidApp.package.not_in(found))
            .values(installed=False)
        )


def _has_other_phone(db: Session, device: KidDevice, now: datetime) -> bool:
    """Cu două telefoane folosite, ce lipsește de pe unul poate fi pe celălalt, iar `kid_apps` nu spune pe care."""
    other = select(KidPhoneState.device_id).join(Device, Device.id == KidPhoneState.device_id).where(
        KidPhoneState.kid_id == device.kid_id,
        KidPhoneState.device_id != device.device_id,
        KidPhoneState.reported_at > now - SILENT_AFTER,
        Device.revoked_at.is_(None),
    )
    return db.scalar(other.limit(1)) is not None


# ------------------------------------------------------------- regulile


def policy_out(db: Session, access: KidAccess, device: KidDevice, now: datetime) -> PhonePolicy:
    """Ce e oprit a hotărât cineva, deci se trimite și înainte de informare. În pauză telefonul e la un adult."""
    kid_id = access.kid.id
    paused = is_paused(device, now)
    blocked = [] if paused else apps.blocked(db, kid_id)
    items = catalog.items_out(db, blocked, kid_id)
    pending = db.scalars(
        select(KidRequest.target).where(
            KidRequest.kid_id == kid_id,
            KidRequest.kind == apps.APP,
            KidRequest.state == KidRequestState.OPEN.value,
        )
    )
    return PhonePolicy(
        blocked=[BlockedApp(package=package, title=items[package].title) for package in blocked],
        pending=list(pending),
        messages_enabled=not paused and access.notice_seen and messages.enabled(db, kid_id),
        search_enabled=not paused and access.notice_seen and kids_settings.chrome_search,
    )
