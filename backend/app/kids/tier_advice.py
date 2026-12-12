"""Propunerea de treaptă, după un profil nou: reguli simple, din cifrele ultimelor două săptămâni.

Cel mult una la 14 zile și doar cu un pas. În sus: cereri aprobate, limita respectată, aproape nimic după
22:00, puține încercări blocate. În jos: cel puțin două semne contrare. Motivul spune chiar cifrele
folosite. Alertele nu intră aici. Se aplică la „Da” de la un tutore
(`advice_store.py`) sau, sub treapta maximă aleasă de el, de agent (`agent/limits.py`).
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.contracts_kids import KidEventKind, KidRequestState
from app.db import new_id
from app.db_kids import TITLE_LENGTH, KidEvent, KidRequest, KidSettings, KidTierAdvice
from app.kids.advice_store import DECLINED, OPEN
from app.kids.agent import settings as agent_settings
from app.kids.profile_facts import LIMIT_TOLERANCE, count_ro, daily_minutes, late_minutes, minutes_ro
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger(__name__)

PERIOD = timedelta(days=14)
MIN_ACTIVE_DAYS = 7          # zile cu YouTube din 14; sub atât nu propunem nimic

UP_MIN_APPROVED = 3
UP_MAX_LATE = 15             # minute în două săptămâni
UP_MAX_BLOCKED = 3

DOWN_SIGNS = 2               # câte semne trebuie ca să propunem un pas în jos
DOWN_MIN_DENIED = 3
DOWN_MIN_OVER_DAYS = 4
DOWN_MIN_LATE = 90
DOWN_MIN_BLOCKED = 10

_TIER_TEXT = {
    1: "la treapta 1 vede doar ce aprobi tu, fără căutare",
    2: "la treapta 2 poate căuta, iar pentru ce e nou îți cere voie",
    3: "la treapta 3 caută cu filtru strict, minus ce ai blocat",
}


@dataclass(frozen=True)
class Figures:
    approved: int
    denied: int
    active_days: int
    over_limit_days: int | None      # None = fără limită setată
    late: int
    blocked: int


def consider(db: Session, settings: KidSettings, zone: ZoneInfo, now: datetime) -> None:
    """Salvează cel mult o propunere nouă; o propunere rămasă de la altă treaptă se închide."""
    kid_id = settings.kid_id
    recent = db.scalar(
        select(KidTierAdvice.id)
        .where(KidTierAdvice.kid_id == kid_id, KidTierAdvice.created_at > now - PERIOD)
        .limit(1)
    )
    if recent is not None:
        return
    advice = fresh(db, settings, zone, now)
    if advice is None:
        return
    to_tier, reason = advice
    db.execute(
        update(KidTierAdvice)
        .where(KidTierAdvice.kid_id == kid_id, KidTierAdvice.state == OPEN)
        .values(state=DECLINED, answered_at=now)
    )
    row = KidTierAdvice(
        id=new_id("adv"),
        kid_id=kid_id,
        from_tier=settings.tier,
        to_tier=to_tier,
        reason=reason[:TITLE_LENGTH],
        state=OPEN,
        created_at=now,
    )
    db.add(row)
    db.flush()
    agent = agent_settings.working(db, kid_id)
    if agent is None or to_tier > max(agent.max_tier, settings.tier):
        # Sub treapta lui maximă o aplică agentul, iar tutorii află din rezumatul lui de seară.
        notify_guardians(db, kid_id, KidPush.KID_TIER, now)
    log.info("kids.tier_advice kid_id=%s advice_id=%s from=%d to=%d", kid_id, row.id, row.from_tier, to_tier)


def fresh(db: Session, settings: KidSettings, zone: ZoneInfo, now: datetime) -> tuple[int, str] | None:
    """Ce s-ar propune acum, din cifrele de azi: o propunere rămasă fără răspuns poate avea două săptămâni."""
    return _choose(settings.tier, _figures(db, settings, zone, now))


def _figures(db: Session, settings: KidSettings, zone: ZoneInfo, now: datetime) -> Figures:
    since = now - PERIOD
    answered = dict(
        db.execute(
            select(KidRequest.state, func.count())
            .where(KidRequest.kid_id == settings.kid_id, KidRequest.answered_at > since)
            .group_by(KidRequest.state)
        ).all()
    )
    blocked = db.scalar(
        select(func.count()).where(
            KidEvent.kid_id == settings.kid_id,
            KidEvent.kind == KidEventKind.BLOCKED.value,
            KidEvent.at > since,
            KidEvent.at <= now,
        )
    )
    days = daily_minutes(db, settings.kid_id, zone, since, now)
    limit = settings.daily_minutes
    return Figures(
        approved=answered.get(KidRequestState.APPROVED.value, 0),
        denied=answered.get(KidRequestState.DENIED.value, 0),
        active_days=sum(1 for minutes in days.values() if minutes),
        over_limit_days=None
        if limit is None
        else sum(1 for minutes in days.values() if minutes > limit + LIMIT_TOLERANCE),
        late=late_minutes(db, settings.kid_id, zone, since, now),
        blocked=blocked or 0,
    )


def _choose(tier: int, figures: Figures) -> tuple[int, str] | None:
    if figures.active_days < MIN_ACTIVE_DAYS:
        return None
    if tier < 3 and (reason := _step_up(figures)):
        return tier + 1, f"{reason} Dacă vrei, {_TIER_TEXT[tier + 1]}."
    if tier > 1 and (reason := _step_down(figures)):
        return tier - 1, f"{reason} Poate ajută o vreme un pas înapoi: {_TIER_TEXT[tier - 1]}."
    return None


def _step_up(f: Figures) -> str | None:
    """Toate condițiile deodată; motivul le spune pe cele care au contat."""
    if (
        f.approved < UP_MIN_APPROVED
        or f.denied * 3 > f.approved
        or f.over_limit_days
        or f.late > UP_MAX_LATE
        or f.blocked > UP_MAX_BLOCKED
    ):
        return None
    total = f.approved + f.denied
    parts = [f"au fost aprobate {f.approved} din {count_ro(total, 'o cerere', 'cereri')}"]
    if f.over_limit_days == 0:
        parts.append("limita zilnică a fost respectată")
    parts.append("aproape deloc YouTube după ora 22:00")
    return f"În ultimele două săptămâni: {', '.join(parts)}."


def _step_down(f: Figures) -> str | None:
    """Cel puțin două semne; fiecare apare în motiv cu cifra lui."""
    signs: list[str] = []
    if f.denied >= DOWN_MIN_DENIED and f.denied > f.approved:
        signs.append(count_ro(f.denied, "o cerere refuzată", "cereri refuzate"))
    if (f.over_limit_days or 0) >= DOWN_MIN_OVER_DAYS:
        signs.append(f"{count_ro(f.over_limit_days or 0, 'o zi', 'zile')} peste limita de minute")
    if f.late >= DOWN_MIN_LATE:
        signs.append(f"{minutes_ro(f.late)} de YouTube după ora 22:00")
    if f.blocked >= DOWN_MIN_BLOCKED:
        signs.append(count_ro(f.blocked, "o încercare blocată", "încercări blocate"))
    if len(signs) < DOWN_SIGNS:
        return None
    return f"În ultimele două săptămâni: {', '.join(signs)}."
