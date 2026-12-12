"""Limitele puse de un tutore. Fără profilul scris de părinte, agentul nu se poate porni."""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import select
from sqlalchemy import update as sql_update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.config import settings as app_settings
from app.config_kids import kids_settings
from app.contracts_agent import AgentSettingsOut, AgentSettingsUpdate
from app.db_agent import KidAgentSettings, KidParentProfile
from app.db_phone import KidApp
from app.family import errors
from app.kids.access import KidAccess
from app.kids.phone import apps

log = logging.getLogger("vatra.kids.agent")

_PROFILE_FIRST = "Scrie întâi ce știi tu despre copil. Din asta învață Vatra ce se potrivește."


def current(db: Session, kid_id: str) -> KidAgentSettings | None:
    return db.scalar(
        select(KidAgentSettings).where(KidAgentSettings.kid_id == kid_id).execution_options(populate_existing=True)
    )


def working(db: Session, kid_id: str) -> KidAgentSettings | None:
    """Limitele, doar dacă agentul e pornit și are cu ce lucra; altfel totul merge ca înainte de el."""
    row = current(db, kid_id)
    if row is None or not row.enabled or not kids_settings.agent or not app_settings.llm_enabled:
        return None
    if not _has_profile(db, kid_id):
        return None
    return row


def settings_out(db: Session, access: KidAccess) -> AgentSettingsOut:
    row = current(db, access.kid.id)
    return AgentSettingsOut(
        enabled=row.enabled if row else False,
        min_minutes=row.min_minutes if row else None,
        max_minutes=row.max_minutes if row else None,
        max_tier=row.max_tier if row else access.settings.tier,
        has_parent_profile=_has_profile(db, access.kid.id),
    )


def update(db: Session, access: KidAccess, body: AgentSettingsUpdate, now: datetime) -> None:
    """Tot conținutul, dintr-o dată. 409 la pornire fără profilul părintelui."""
    kid_id = access.kid.id
    if body.enabled and not _has_profile(db, kid_id):
        raise errors.conflict(_PROFILE_FIRST)
    values = {**body.model_dump(), "updated_by": access.caller.id, "updated_at": now}
    before = current(db, kid_id)
    if before is None or (before.min_minutes, before.max_minutes) != (body.min_minutes, body.max_minutes):
        values["limits_at"] = now      # doar atunci: pornirea sau treapta maximă nu spun nimic despre minute
    db.execute(
        insert(KidAgentSettings)
        .values(kid_id=kid_id, **values)
        .on_conflict_do_update(index_elements=[KidAgentSettings.kid_id], set_=values)
    )
    if body.enabled and (before is None or not before.enabled):
        apps.recheck(db, KidApp.kid_id == kid_id)
    log.info("kids.agent_settings kid_id=%s enabled=%d by=%s", kid_id, body.enabled, access.caller.id)


def minutes_chosen(db: Session, kid_id: str, now: datetime) -> None:
    """Un tutore a ales limita zilnică: dacă e în afara limitelor agentului, rămâne cum a ales."""
    db.execute(sql_update(KidAgentSettings).where(KidAgentSettings.kid_id == kid_id).values(minutes_at=now))


def _has_profile(db: Session, kid_id: str) -> bool:
    return db.scalar(select(KidParentProfile.kid_id).where(KidParentProfile.kid_id == kid_id)) is not None
