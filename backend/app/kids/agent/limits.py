"""Minutele și treapta: agentul le schimbă doar între limitele părintelui, rar și câte puțin. Doar cifre, fără model.

Minutele: cel mult 15 pe săptămână. Treapta: cel mult un pas la 14 zile, după aceleași semne ca propunerea de treaptă
(`tier_advice.py`). `kid_settings.updated_at` se schimbă la orice modificare, de om sau de agent, deci o schimbare
făcută de părinte oprește agentul la fel de mult ca una a lui. După „Întoarce”, minutele nu se mai schimbă până când
părintele alege alte minute minime sau maxime, iar treapta până când salvează din nou setările agentului. Funcțiile nu
fac commit.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_agent import MIN_MINUTES_STEP, AgentActionKind
from app.db_agent import KidAgentAction, KidAgentSettings
from app.db_kids import KidSettings, KidTierAdvice
from app.kids import advice_store, tier_advice
from app.kids.access import KidAccess, family_zone
from app.kids.agent import ledger
from app.kids.profile_facts import count_ro, daily_minutes, late_minutes, minutes_ro

log = logging.getLogger("vatra.kids.agent")

MINUTES_EVERY = timedelta(days=7)
TIER_EVERY = timedelta(days=14)
_NEAR_LIMIT = 5          # minute: „a folosit aproape tot timpul”
_FULL_DAYS = 4           # câte zile din 7 cu tot timpul folosit, ca să primească mai mult
_OVER_DAYS = 3
_LATE_OK, _LATE_MUCH = 15, 60     # minute după ora 22:00, într-o săptămână


def adjust_minutes(db: Session, access: KidAccess, agent: KidAgentSettings, now: datetime) -> bool:
    low, high = agent.min_minutes, agent.max_minutes
    if low is None or high is None or _undone(db, access.kid.id, AgentActionKind.MINUTES, agent.limits_at):
        return False
    settings = _locked(db, access.kid.id)
    if settings is None:
        return False
    current = settings.daily_minutes
    if current is None or not low <= current <= high:
        if agent.minutes_at is not None and agent.limits_at is not None and agent.minutes_at > agent.limits_at:
            return False      # părintele a ales valoarea asta după ce a pus limitele: rămâne a lui
        target = high if current is None or current > high else low
        return _set_minutes(db, settings, target, "Am adus minutele între limitele puse de tine.", now)
    if settings.updated_at > now - MINUTES_EVERY:
        return False
    zone = family_zone(db, access.kid)
    since = now - MINUTES_EVERY
    days = daily_minutes(db, access.kid.id, zone, since, now)
    late = late_minutes(db, access.kid.id, zone, since, now)
    over = sum(1 for minutes in days.values() if minutes > current + _NEAR_LIMIT)
    full = sum(1 for minutes in days.values() if minutes >= current - _NEAR_LIMIT)
    if over >= _OVER_DAYS or late >= _LATE_MUCH:
        signs = [count_ro(over, "o zi", "zile") + " peste limită"] if over >= _OVER_DAYS else []
        signs += [f"{minutes_ro(late)} după ora 22:00"] if late >= _LATE_MUCH else []
        reason = f"Săptămâna trecută: {' și '.join(signs)}."
        return _set_minutes(db, settings, max(low, current - MIN_MINUTES_STEP), reason, now)
    if full >= _FULL_DAYS and over == 0 and late <= _LATE_OK:
        reason = f"În {count_ro(full, 'o zi', 'zile')} a folosit tot timpul, fără să treacă peste limită și fără seri târzii."
        return _set_minutes(db, settings, min(high, current + MIN_MINUTES_STEP), reason, now)
    return False


def apply_tier_advice(db: Session, access: KidAccess, agent: KidAgentSettings, now: datetime) -> bool:
    """Aplică propunerea deschisă, dacă rămâne sub treapta maximă. Altfel ea așteaptă părintele, ca înainte."""
    kid_id = access.kid.id
    settings = _locked(db, kid_id)
    if settings is None or settings.updated_at > now - TIER_EVERY:
        return False
    advice = db.scalar(
        select(KidTierAdvice)
        .where(KidTierAdvice.kid_id == kid_id, KidTierAdvice.state == advice_store.OPEN)
        .order_by(KidTierAdvice.created_at.desc())
        .limit(1)
        .with_for_update()
    )
    if advice is None or advice.from_tier != settings.tier or advice.to_tier > max(agent.max_tier, settings.tier):
        return False
    if _undone(db, kid_id, AgentActionKind.TIER, agent.updated_at):
        return False
    now_fits = tier_advice.fresh(db, settings, family_zone(db, access.kid), now)
    if now_fits is None or now_fits[0] != advice.to_tier:
        return False      # cifrele s-au schimbat de la propunere
    old = settings.tier
    settings.tier, settings.updated_at = advice.to_tier, now
    advice.state, advice.answered_at = advice_store.ACCEPTED, now
    facts = now_fits[1].split(" Dacă vrei", 1)[0].split(" Poate ajută", 1)[0]   # doar cifrele, nu și întrebarea
    ledger.record(
        db, kid_id, AgentActionKind.TIER, facts, now, old={"value": old}, new={"value": advice.to_tier}
    )
    log.info("kids.agent_tier kid_id=%s from=%d to=%d", kid_id, old, advice.to_tier)
    return True


def _set_minutes(db: Session, settings: KidSettings, target: int, reason: str, now: datetime) -> bool:
    old = settings.daily_minutes
    if target == old:
        return False
    settings.daily_minutes, settings.updated_at = target, now
    ledger.record(
        db, settings.kid_id, AgentActionKind.MINUTES, reason, now, old={"value": old}, new={"value": target}
    )
    log.info("kids.agent_minutes kid_id=%s", settings.kid_id)
    return True


def _locked(db: Session, kid_id: str) -> KidSettings | None:
    return db.scalar(
        select(KidSettings)
        .where(KidSettings.kid_id == kid_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )


def _undone(db: Session, kid_id: str, kind: AgentActionKind, limits_saved: datetime | None) -> bool:
    """Părintele a întors ultima schimbare (sau a spus „Nu” treptei) și n-a mai salvat limitele de atunci."""
    closed = db.scalar(
        select(KidAgentAction.closed_at)
        .where(
            KidAgentAction.kid_id == kid_id,
            KidAgentAction.kind == kind.value,
            KidAgentAction.state == ledger.UNDONE,
        )
        .order_by(KidAgentAction.closed_at.desc())
        .limit(1)
    )
    return closed is not None and (limits_saved is None or closed > limits_saved)
