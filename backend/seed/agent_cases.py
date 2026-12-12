"""Cazurile grele ale agentului: ajutorul ascuns, canalul și video-urile lui, „Nu”-ul și minutele alese de părinte.

Le rulează `agent_probe.py`, între cazurile lui, pe același copil.
"""

from __future__ import annotations

from datetime import timedelta
from typing import Any
from unittest.mock import patch
from uuid import uuid4

from sqlalchemy import delete, select, update

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_kids import TargetKind
from app.db import Member, session_scope, utcnow
from app.db_agent import KidProfileCompare
from app.db_kids import KidProfile, KidSettings, KidTierAdvice, YoutubeItem
from app.kids import help_targets, profile_store
from app.kids.access import KidAccess
from app.kids.agent import act, compare, limits
from app.kids.agent import settings as agent_settings
from app.llm import AgentOutcome
from seed.agent_fakes import ADULT_CHANNEL, on_channel
from seed.agent_steps import action_on, actions, ask, set_kid
from seed.kids_probe import Caller, check, event, tables_with

HELP_STATUS, SLOW_DOWN = 422, 429
HELP_SITE = "help.exemplu-proba.ro"
LIMITS = {"enabled": True, "min_minutes": 30, "max_minutes": 90, "max_tier": 2}


def _video(name: str, channel: str | None = None) -> str:
    target = f"{name:_<11}"
    if channel:
        on_channel[target] = channel
    return target


def _channel(letter: str) -> str:
    return "UC" + letter * 22


def forget_help() -> None:
    """Țintele de ajutor se țin minte pentru toți copiii, deci și de la o rulare la alta."""
    videos = [(TargetKind.VIDEO, _video(name)) for name in ("help", "help2", "help3", "help4")]
    with session_scope() as db:
        help_targets.forget(db, [*videos, (TargetKind.SITE, HELP_SITE)])


def probe_rules(parent: Caller, device: Caller, kid_id: str) -> None:
    _help_leaves_no_trace(parent, device, kid_id)
    _help_past_limits(parent, device, kid_id)
    _channel_and_videos(parent, device, kid_id)
    _tier_refused(parent, kid_id)
    _minutes_chosen(parent, kid_id)


def _help_leaves_no_trace(parent: Caller, device: Caller, kid_id: str) -> None:
    """Browserul trimite „oprit” înainte ca un copil să poată cere voie: și rândul acela trebuie să dispară."""
    def send(*events: dict[str, Any]) -> int:
        return device.ask("POST", "me/kid/events", {"events": list(events)})["accepted"]

    def minutes() -> int:
        return sum(day["watch_minutes"] for day in parent.ask("GET", f"kids/{kid_id}/history?days=7")["days"])

    video, site = _video("help2"), HELP_SITE
    send(
        event("BLOCKED", video_id=video), event("WATCH", video_id=video, seconds=120),
        event("BLOCKED", domain=site), event("SITE", domain=site),
    )
    before, watched = [bool(tables_with(target)) for target in (video, site)], minutes()
    seen = [
        device.status("POST", "me/kid/requests", {"kind": kind, "target": target})
        for kind, target in (("VIDEO", video), ("SITE", site))
    ]
    left = tables_with(video) + tables_with(site)
    ok = before == [True, True] and seen == [HELP_STATUS] * 2 and not left and minutes() == watched
    check("strigăt de ajutor → iese și din istoric, minutele rămân", ok, [before, seen, left])
    send(event("BLOCKED", video_id=video), event("BLOCKED", domain=site), event("SITE", domain=site))
    left = tables_with(video) + tables_with(site)
    check("… și nu mai intră nici mai târziu", not left, left)


def _help_past_limits(parent: Caller, device: Caller, kid_id: str) -> None:
    def waiting() -> list[str]:
        return [item["item"]["target"] for item in parent.ask("GET", f"kids/{kid_id}/requests")]

    with patch.object(act, "MAX_ALLOWS_PER_DAY", 0):
        state = ask(device, _video("good3"))["state"]
        seen = device.status("POST", "me/kid/requests", {"kind": "VIDEO", "target": _video("help3")})
    ok = state == "OPEN" and seen == HELP_STATUS
    check("limita de aprobări atinsă → „da” e al părintelui, ajutorul tot se vede", ok, [state, seen])
    with patch.object(act, "_per_kid", SlidingWindowLimiter(limit=0, window_s=60)):
        seen = device.status("POST", "me/kid/requests", {"kind": "VIDEO", "target": _video("help4")})
    check("prea multe pe oră → mai așteaptă, nu ajunge necitit la părinte", seen == SLOW_DOWN and _video("help4") not in waiting(), seen)


def _channel_and_videos(parent: Caller, device: Caller, kid_id: str) -> None:
    undone, half, trusted = _channel("i"), _channel("j"), _channel("k")
    first = ask(device, undone, "CHANNEL")["state"]
    parent.ask("POST", f"kids/{kid_id}/agent/actions/{action_on(parent, kid_id, undone)['id']}/undo", {})
    seen = ask(device, _video("onundone", undone))["state"]
    check("video de pe un canal întors de părinte → la părinte", (first, seen) == ("APPROVED", "OPEN"), [first, seen])

    video = _video("onhalf", half)
    first = ask(device, video)["state"]
    parent.ask("POST", f"kids/{kid_id}/agent/actions/{action_on(parent, kid_id, video)['id']}/undo", {})
    with session_scope() as db:
        db.merge(YoutubeItem(kind="VIDEO", youtube_id=video, title="good", channel_id=half, fetched_at=utcnow()))
    seen = ask(device, half, "CHANNEL")["state"]
    with session_scope() as db:
        db.execute(delete(YoutubeItem).where(YoutubeItem.youtube_id == video))
    check("canalul unui video scos de părinte → la părinte", (first, seen) == ("APPROVED", "OPEN"), [first, seen])

    parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "CHANNEL", "target": trusted, "decision": "ALLOW"})
    seen = ask(device, _video("bad5", trusted))["state"]
    check("video rău pe un canal permis de părinte → la părinte", seen == "OPEN", seen)
    seen = ask(device, ADULT_CHANNEL, "CHANNEL")["state"]
    check("canal cu un video de la 18 ani → la părinte", seen == "OPEN", seen)


def _later(kid_id: str, change: Any) -> tuple[bool, int, int | None]:
    """Ce ar face agentul peste 30 de zile, fără să se salveze: (a schimbat?, treapta, minutele)."""
    with session_scope() as db:
        kid, settings = db.get(Member, kid_id), db.get(KidSettings, kid_id)
        agent = agent_settings.current(db, kid_id)
        made = change(db, KidAccess(kid=kid, settings=settings, caller=kid), agent, utcnow() + timedelta(days=30))
        seen = made, settings.tier, settings.daily_minutes
        db.rollback()
    return seen


def _tier_refused(parent: Caller, kid_id: str) -> None:
    def propose() -> str:
        advice_id = f"adv_{uuid4().hex[:12]}"
        with session_scope() as db:
            db.add(
                KidTierAdvice(
                    id=advice_id, kid_id=kid_id, from_tier=2, to_tier=1, state="OPEN", reason="Probă.", created_at=utcnow()
                )
            )
        return advice_id

    shown, first = len(actions(parent, kid_id)), propose()
    fits = patch.object(limits.tier_advice, "fresh", lambda *_: (1, "Cifre de azi."))
    with fits:
        before = _later(kid_id, limits.apply_tier_advice)[:2]
    stale = _later(kid_id, limits.apply_tier_advice)[:2]
    check("propunere veche, cifrele nu o mai susțin → nu se aplică", (before, stale) == ((True, 1), (False, 2)), [before, stale])
    parent.ask("POST", f"kids/{kid_id}/tier-advice/{first}/answer", {"accept": False})
    propose()
    with fits:
        seen = _later(kid_id, limits.apply_tier_advice)[:2]
    ok = seen == (False, 2) and len(actions(parent, kid_id)) == shown
    check("părintele a spus „Nu” treptei → agentul nu o mai schimbă", ok, seen)
    with session_scope() as db:
        db.execute(update(KidTierAdvice).where(KidTierAdvice.kid_id == kid_id).values(state="DECLINED"))


def _minutes_chosen(parent: Caller, kid_id: str) -> None:
    def minutes() -> int | None:
        return _later(kid_id, limits.adjust_minutes)[2]

    def save(**changed: Any) -> None:
        parent.ask("PUT", f"kids/{kid_id}/agent", {**LIMITS, **changed})

    parent.ask("PUT", f"kids/{kid_id}/settings", {"daily_minutes": 120})
    save(max_tier=3)
    seen = minutes()
    check("minutele alese de părinte rămân, deși a schimbat altceva la agent", seen == 120, seen)
    save(max_minutes=100)
    parent.ask("PUT", f"kids/{kid_id}/settings", {"pin": "4711"})
    seen = minutes()
    check("limite noi, apoi doar un PIN nou → agentul le respectă", seen == 100, seen)
    save()


def probe_profile_kept(kid_id: str) -> None:
    """Profilul AI și comparația, când modelul nu merge sau nu are ce spune."""
    def stored(column: Any) -> Any:
        with session_scope() as db:
            return db.scalar(select(column).where(column.class_.kid_id == kid_id))

    with session_scope() as db:
        db.execute(update(KidProfile).where(KidProfile.kid_id == kid_id).values(source="AI"))
    made = stored(KidProfile.created_at)
    with session_scope() as db:
        profile_store.generate(db, db.get(Member, kid_id), db.get(KidSettings, kid_id), utcnow())
        db.commit()
    ok = (stored(KidProfile.source), stored(KidProfile.created_at)) == ("AI", made)
    check("model căzut → profilul AI din săptămâna asta rămâne", ok, stored(KidProfile.source))

    calls: list[str] = []

    def silent(name: str, _system: str, _data: str, output: Any, *_: Any, **__: Any) -> AgentOutcome:
        calls.append(name)
        return AgentOutcome(output(notes=[]), False, None, None)

    def refresh(notice: int) -> int:
        set_kid(kid_id, notice_version=notice)
        with session_scope() as db:
            compare.refresh(db, kid_id)
        return len(calls)

    with session_scope() as db:
        db.execute(delete(KidProfileCompare).where(KidProfileCompare.kid_id == kid_id))
    with patch.object(compare, "run_agent_sync", silent):
        seen = [refresh(1), refresh(2), refresh(2)]
    check("comparația: după informare, și o singură dată când nu e nimic de spus", seen == [0, 1, 1], seen)

