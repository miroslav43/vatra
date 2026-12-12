"""Modelul și YouTube false pentru `agent_probe.py`: ținta spune prin numele ei ce ar răspunde modelul."""

from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import replace
from typing import Any
from unittest.mock import patch
from uuid import uuid4

from app.contracts import ShieldAction
from app.contracts_kids import TargetKind
from app.kids import danger, profile_agent, youtube
from app.kids.agent import compare, context, daily, facts, judge, pick
from app.kids.agent import settings as agent_settings
from app.kids.youtube_api import YtData, YtDetails
from app.llm import AgentOutcome
from app.shield.fetch import PageSnapshot

SECRET = f"zq{uuid4().hex[:12]}"       # în profilul părintelui: nu are voie să ajungă la copil
CHANNEL, BAD_CHANNEL, OTHER_CHANNEL, CLOSED_CHANNEL, ADULT_CHANNEL = (f"UC{letter * 22}" for letter in "abceh")
GOOD, BAD, VAGUE, BROKEN, HELP, RACE, HIDDEN, TWICE, NO_AGE, CLOSED = (f"{name:_<11}" for name in (
    "good", "bad", "vague", "broken", "help", "race", "hidden", "twice", "noage", "closed"
))
PARENT = {"age": 9, "likes": "dinozauri", "avoid": ["HORROR"], "notes": f"notă {SECRET}", "traits": {"CURIOSITY": 4}}

on_channel = {HIDDEN: BAD_CHANNEL, CLOSED: CLOSED_CHANNEL}
during_judge: list[Callable[[], Any]] = []     # ce se întâmplă „cât gândește” modelul


def fake_known(_db: Any, targets: Any, _now: Any) -> dict[Any, YtData]:
    found: dict[Any, YtData] = {}
    for kind, target in targets:
        if kind is TargetKind.SITE:
            continue
        channel = on_channel.get(target, CHANNEL) if kind is TargetKind.VIDEO else target
        title = target.strip("_") if kind is TargetKind.VIDEO else {BAD_CHANNEL: "bad"}.get(target, "good")
        found[kind, target] = YtData(
            kind, target, title, channel_id=channel, channel_title="Canal de probă", made_for_kids=False
        )
    return found


def _judge_out(title: str) -> judge.JudgeOut:
    yes, no = judge.Answer.YES, judge.Answer.NO
    out = judge.JudgeOut(
        known=True, age_fit=yes, contains=[], against_parent=no, cry_for_help=title.startswith("help"), reason=f"Motiv {title}."
    )
    if title.startswith("bad"):
        return out.model_copy(update={"contains": ["HORROR"]})
    return out.model_copy(update={"known": False}) if title == "vague" else out


def fake_agent(name: str, _system: str, data: str, output: Any, _timeout: float, fallback: Any, **_: Any) -> Any:
    if name == judge.AGENT_NAME:
        while during_judge:
            during_judge.pop()()
        wanted = json.loads(data)["cerut"]
        title = wanted.get("titlu") or wanted.get("nume")
        if title == "broken":
            return AgentOutcome(fallback(), True, None, "probă")
        return AgentOutcome(_judge_out(title), False, None, None)
    if name == compare.AGENT_NAME:
        return AgentOutcome(output(notes=[{"kind": "NEW", "text": f"Ceva nou {SECRET}."}]), False, None, None)
    if name == pick.AGENT_NAME:
        offered = [channel["id"] for channel in json.loads(data)["canale"]]
        return AgentOutcome(output(channels=offered[:1], search="dinozauri"), False, None, None)
    if name == danger.AGENT_NAME:
        return AgentOutcome(output(label="SAFE", maybe_family=False), False, None, None)
    return AgentOutcome(fallback(), True, None, "probă")


async def fake_site(domain: str) -> tuple[ShieldAction, PageSnapshot]:
    """Titlul paginii = prima parte a domeniului: `help.exemplu.ro` se judecă la fel ca video-ul HELP."""
    return ShieldAction.ALLOW, PageSnapshot(domain, domain, (), domain.split(".")[0], "", "")


def patches() -> list[Any]:
    """Tot ce se înlocuiește în procesul sondei."""
    on = replace(agent_settings.kids_settings, agent=True, title_analysis=True)
    found = [patch.object(module, "kids_settings", on) for module in (agent_settings, context, facts, daily)]
    found += [patch.object(module, "run_agent_sync", fake_agent) for module in (judge, compare, pick, danger, profile_agent)]
    found += [
        patch.object(agent_settings, "app_settings", replace(agent_settings.app_settings, llm_enabled=True)),
        patch.object(youtube, "known", fake_known),
        patch.object(youtube, "details", lambda _kind, target: None if target == NO_AGE else YtDetails("Descriere de probă")),
        patch.object(facts, "_uploads", lambda target: (["good"], target == ADULT_CHANNEL)),
        patch.object(facts, "_read_site", fake_site),
        patch.object(youtube, "search", lambda _db, _query, _now: [
            youtube._item(
                (TargetKind.VIDEO, f"{'found':_<11}"), YtData(TargetKind.VIDEO, f"{'found':_<11}", "good", OTHER_CHANNEL)
            )
        ]),
    ]
    return found
