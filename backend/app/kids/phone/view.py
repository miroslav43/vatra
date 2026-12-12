"""„Telefonul” unui copil, pentru tutore: ce aplicații are, cât le folosește și ce e de hotărât.

Aplicațiile de ajutor nu apar aici în niciun fel (`apps.visible`). Cele ale telefonului, care oricum nu se pot opri, apar
doar dacă au minute. Nimic nu se arată înainte ca un copil să citească informarea.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_kids import Decision
from app.contracts_phone import AppCategory, AppState, KidAppOut, KidPhoneOut, PhoneOut, PhonePermissions
from app.db import Device
from app.db_agent import KidAgentAction
from app.db_kids import KidApproval, KidDevice
from app.db_phone import KidApp, KidPhoneState
from app.kids.access import KidAccess, family_zone
from app.kids.agent import ledger
from app.kids.agent import settings as agent_settings
from app.kids.phone import apps, catalog, messages, usage

_FIRST = {AppState.CHECK: 0, AppState.BLOCKED: 1}      # restul, după minute


def phone_out(db: Session, access: KidAccess, now: datetime) -> KidPhoneOut:
    kid_id = access.kid.id
    enabled = messages.enabled(db, kid_id)
    if not access.notice_seen:
        return KidPhoneOut(phones=[], apps=[], messages_enabled=enabled)
    return KidPhoneOut(phones=_phones(db, kid_id), apps=_apps(db, access, now), messages_enabled=enabled)


def _phones(db: Session, kid_id: str) -> list[PhoneOut]:
    rows = db.execute(
        select(KidPhoneState, KidDevice.label)
        .join(KidDevice, KidDevice.device_id == KidPhoneState.device_id)
        .join(Device, Device.id == KidPhoneState.device_id)
        .where(KidPhoneState.kid_id == kid_id, Device.revoked_at.is_(None))
        .order_by(KidPhoneState.reported_at.desc())
    )
    return [
        PhoneOut(
            label=label,
            reported_at=row.reported_at,
            permissions=PhonePermissions(
                usage=row.usage, overlay=row.overlay, messages=row.messages, shield=row.shield
            ),
        )
        for row, label in rows
    ]


def _apps(db: Session, access: KidAccess, now: datetime) -> list[KidAppOut]:
    """De verificat întâi, apoi oprite, apoi după minute."""
    kid_id = access.kid.id
    found = apps.visible(db, kid_id, now, checking=agent_settings.working(db, kid_id) is not None)
    decisions = _decisions(db, kid_id)
    by_agent = _reasons(db, kid_id, active=True)
    taken_out = _reasons(db, kid_id, active=False).keys()
    spent = usage.minutes(db, kid_id, now.astimezone(family_zone(db, access.kid)).date())
    packages = [row.package for row in found]
    items, known = catalog.items_out(db, packages, kid_id), catalog.rows(db, packages)
    result: list[KidAppOut] = []
    for row in found:
        package, minutes = row.package, spent.get(row.package, usage.Minutes())
        state = _state(row, decisions.get(package), package in taken_out)
        blocked = state is AppState.BLOCKED
        if (not row.installed and not blocked) or (apps.is_protected(package) and not minutes.week):
            continue
        item = known.get(package)
        result.append(
            KidAppOut(
                item=items[package],
                category=AppCategory(item.category) if item else AppCategory.OTHER,
                pegi=item.pegi if item else None,
                state=state,
                by_agent=blocked and package in by_agent,
                reason=by_agent.get(package) if blocked else row.reason if state is AppState.CHECK else None,
                minutes_today=minutes.today,
                minutes_week=minutes.week,
                late_minutes_week=minutes.late_week,
            )
        )
    return sorted(
        result,
        key=lambda app: (
            _FIRST.get(app.state, 2), -app.minutes_week, -app.minutes_today, app.item.title.casefold(), app.item.target
        ),
    )


def _state(row: KidApp, decision: Decision | None, taken_out: bool) -> AppState:
    """Decizia bate ce a aflat verificarea. Una scoasă din listă de un om nu mai întreabă nimic: aplicația e deschisă."""
    if apps.is_protected(row.package):
        return AppState.OK
    if decision is not None:
        return AppState.BLOCKED if decision is Decision.DENY else AppState.ALLOWED
    return AppState.OK if taken_out else AppState(row.state)


def _decisions(db: Session, kid_id: str) -> dict[str, Decision]:
    rows = db.execute(
        select(KidApproval.target, KidApproval.decision).where(
            KidApproval.kid_id == kid_id, KidApproval.kind == apps.APP
        )
    )
    return {package: Decision(decision) for package, decision in rows}


def _reasons(db: Session, kid_id: str, active: bool) -> dict[str, str | None]:
    """Deciziile agentului încă în vigoare, cu motivul lor, sau cele închise de un om."""
    states = (ledger.ACTIVE,) if active else ledger.BY_HUMAN
    rows = db.execute(
        select(KidAgentAction.target, KidAgentAction.reason).where(
            KidAgentAction.kid_id == kid_id,
            KidAgentAction.target_kind == apps.APP,
            KidAgentAction.state.in_(states),
        )
    )
    return {package: reason for package, reason in rows}
