"""Ce face agentul singur, o dată pe zi pentru fiecare copil (`worker/kids_agent_job.py`).

Oprește canalele văzute de ieri care contrazic ce a cerut părintele, adaugă câteva lucruri potrivite și ajustează
minutele și treapta. Nimic din ce a hotărât un om nu se schimbă. Fiecare pas face commit-ul lui, ca un eșec la YouTube
să nu piardă restul. Nimic din conținut nu se loghează, doar câte decizii a luat.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from datetime import datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts_agent import AgentActionKind
from app.contracts_kids import Decision, KidEventKind, TargetKind
from app.db import Member
from app.db_agent import KidAgentSettings
from app.db_kids import KidApproval, KidEvent, KidSettings, YoutubeItem
from app.kids import danger, youtube
from app.kids.access import KidAccess, day_start, family_zone, still_open
from app.kids.agent import act, context, ledger, limits, settings
from app.kids.agent.facts import collect
from app.kids.agent.judge import Verdict, judge
from app.kids.agent.pick import pick
from app.kids.decisions import OPEN_TIER
from app.kids.phone import apps
from app.kids.push import KidPush, notify_guardians
from app.kids.recommendations import channels
from app.kids.youtube import YoutubeError

log = logging.getLogger("vatra.kids.agent")

MAX_ADDS_PER_DAY = 3
MAX_ADDS_PER_WEEK = 10
MAX_CHANNELS_CHECKED = 12
MAX_CANDIDATES = 8                  # câte rezultate ale căutării se judecă
_MIN_WATCHED_S = 120                # un canal deschis din greșeală nu se judecă
_ACTIVE = timedelta(days=3)         # fără activitate, nu adăugăm nimic
_MAX_WATCHED_TITLES = 10
DIGEST_FROM_HOUR = 18


def run(db: Session, kid: Member, now: datetime) -> int | None:
    """Verificarea zilnică; None dacă agentul nu lucrează sau a lucrat deja azi. Întoarce câte decizii a luat."""
    agent = settings.working(db, kid.id)
    kid_settings = db.get(KidSettings, kid.id)
    if agent is None or kid_settings is None:
        return None
    access = KidAccess(kid=kid, settings=kid_settings, caller=kid)
    if not access.notice_seen:
        return None
    if agent.last_run_at is not None and agent.last_run_at >= day_start(now, family_zone(db, kid)):
        return None
    since = agent.last_run_at or now - timedelta(days=1)
    last_event = db.scalar(select(func.max(KidEvent.seq)).where(KidEvent.kid_id == kid.id))
    agent.last_run_at = now        # înainte de lucru: o eroare nu repetă apelurile toată ziua
    db.commit()
    made = _limits(db, access, agent, now)
    if kids_settings.title_analysis:
        made += _block(db, access, since, last_event, now)
        made += _add(db, access, last_event, now)
    log.info("kids.agent_daily kid_id=%s made=%d", kid.id, made)
    return made


def digest(db: Session, kid: Member, now: datetime) -> bool:
    """Seara, cel mult o notificare pe zi, doar dacă e ceva nou: o decizie nevăzută sau o aplicație de verificat."""
    zone = family_zone(db, kid)
    today = day_start(now, zone)
    agent = db.scalar(select(KidAgentSettings).where(KidAgentSettings.kid_id == kid.id).with_for_update())
    if agent is None or now.astimezone(zone).hour < DIGEST_FROM_HOUR:
        return False
    last = agent.last_digest_at
    if last is not None and last >= today:
        return False
    if not ledger.unseen(db, kid.id, after=last) and not apps.to_check(db, kid.id, after=last):
        return False
    agent.last_digest_at = now
    notify_guardians(db, kid.id, KidPush.KID_AGENT, now)
    return True


def _limits(db: Session, access: KidAccess, agent: KidAgentSettings, now: datetime) -> int:
    if not still_open(db, access):
        return 0
    made = limits.adjust_minutes(db, access, agent, now) + limits.apply_tier_advice(db, access, agent, now)
    db.commit()
    return made


def _block(db: Session, access: KidAccess, since: datetime, last_event: int | None, now: datetime) -> int:
    """Canalele la care s-a uitat de la ultima verificare. Doar un „nu” clar le oprește; restul rămân cum sunt."""
    kid_id = access.kid.id
    seconds = func.sum(KidEvent.seconds)
    watched = db.scalars(
        select(KidEvent.channel_id)
        .where(
            KidEvent.kid_id == kid_id,
            KidEvent.kind == KidEventKind.WATCH.value,
            KidEvent.channel_id.is_not(None),
            KidEvent.at > since,
        )
        .group_by(KidEvent.channel_id)
        .having(seconds >= _MIN_WATCHED_S)
        .order_by(seconds.desc())
        .limit(MAX_CHANNELS_CHECKED)
    ).all()
    made = 0
    for channel_id in watched:
        if not ledger.is_free(db, kid_id, TargetKind.CHANNEL, channel_id) or _denied(db, kid_id, channel_id):
            continue
        titles = _watched_titles(db, kid_id, channel_id, since)
        made += _judged(
            db, access, TargetKind.CHANNEL, channel_id, Verdict.DENY, AgentActionKind.DENY, last_event, now, watched=titles
        )
    return made


def _add(db: Session, access: KidAccess, last_event: int | None, now: datetime) -> int:
    """La treapta 3 totul e deja deschis, deci nu avem ce adăuga."""
    kid_id, tier = access.kid.id, access.settings.tier
    active = db.scalar(
        select(KidEvent.seq).where(KidEvent.kid_id == kid_id, KidEvent.at > now - _ACTIVE).limit(1)
    )
    this_week = ledger.count_since(db, kid_id, AgentActionKind.ADD, now - timedelta(days=7))
    room = min(MAX_ADDS_PER_DAY, MAX_ADDS_PER_WEEK - this_week)
    known = context.build(db, kid_id, tier)
    if tier >= OPEN_TIER or active is None or room <= 0 or known is None:
        return 0
    offered = [
        c for c in channels() if tier in c.tiers and _untouched(db, kid_id, TargetKind.CHANNEL, c.channel_id)
    ]
    db.commit()
    picks = pick(known, offered)
    candidates = [(TargetKind.CHANNEL, channel_id) for channel_id in picks.channels]
    candidates += _found(db, kid_id, picks.search, now)
    made = 0
    for kind, target in candidates:
        if made >= room:
            break
        made += _judged(db, access, kind, target, Verdict.ALLOW, AgentActionKind.ADD, last_event, now)
    return made


def _found(db: Session, kid_id: str, query: str, now: datetime) -> Iterable[tuple[TargetKind, str]]:
    """Primele rezultate ale căutării, câte unul de pe un canal, fără ce a hotărât deja cineva."""
    if not query:
        return []
    try:
        items = youtube.search(db, query, now)
    except YoutubeError:
        return []
    finally:
        db.commit()
    found: dict[str, tuple[TargetKind, str]] = {}
    for item in items:
        channel = item.channel_id
        if not channel or channel in found or danger.hides_title(item.title):
            continue
        if _untouched(db, kid_id, TargetKind.VIDEO, item.target) and _untouched(
            db, kid_id, TargetKind.CHANNEL, channel
        ):
            found[channel] = (TargetKind.VIDEO, item.target)
    return list(found.values())[:MAX_CANDIDATES]


def _judged(
    db: Session,
    access: KidAccess,
    kind: TargetKind,
    target: str,
    wanted: Verdict,
    action: AgentActionKind,
    last_event: int | None,
    now: datetime,
    watched: list[str] | None = None,
) -> bool:
    """Judecă ținta și scrie decizia doar dacă e exact cea căutată; orice altceva nu schimbă nimic."""
    known = context.build(db, access.kid.id, access.settings.tier)
    db.commit()
    if known is None:
        return False
    result = judge(known, collect(db, kind, target, now, watched))
    if result.verdict is not wanted:
        return False
    if not still_open(db, access) or settings.working(db, access.kid.id) is None:
        db.rollback()
        return False
    if last_event is not None and db.scalar(select(KidEvent.seq).where(KidEvent.seq == last_event)) is None:
        db.rollback()      # „Șterge istoricul” între timp: motivul nu readuce ce s-a șters
        return False
    done = act.decide(db, access.kid.id, kind, target, result, action, now)
    db.commit()
    return done


def _untouched(db: Session, kid_id: str, kind: TargetKind, target: str) -> bool:
    return (
        ledger.is_free(db, kid_id, kind, target) and ledger.active_on(db, kid_id, kind, target) is None
    )


def _denied(db: Session, kid_id: str, channel_id: str) -> bool:
    return (
        db.scalar(
            select(KidApproval.id).where(
                KidApproval.kid_id == kid_id,
                KidApproval.kind == TargetKind.CHANNEL.value,
                KidApproval.target == channel_id,
                KidApproval.decision == Decision.DENY.value,
            )
        )
        is not None
    )


def _watched_titles(db: Session, kid_id: str, channel_id: str, since: datetime) -> list[str]:
    titles = db.scalars(
        select(YoutubeItem.title)
        .join(KidEvent, KidEvent.video_id == YoutubeItem.youtube_id)
        .where(
            YoutubeItem.kind == TargetKind.VIDEO.value,
            KidEvent.kid_id == kid_id,
            KidEvent.channel_id == channel_id,
            KidEvent.at > since,
        )
        .distinct()
        .limit(_MAX_WATCHED_TITLES)
    )
    return [title for title in titles if title and not danger.hides_title(title)]
