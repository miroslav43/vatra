"""Sonda agentului familiei: regulile care nu se negociază (WP-K1), cu un model și un YouTube de probă.

    python -m seed.agent_probe

Rulează în containerul api, pe baza lui, dar aplicația pornește în procesul sondei, ca modelul și YouTube să poată fi
înlocuite: aici se verifică regulile din cod, nu cât de bine judecă modelul (pentru asta: `eval/run_agent_cases.py`).
Își face familiile prin API și le șterge la final. Codul de ieșire: 0 dacă toate cazurile trec, 1 altfel.
"""

from __future__ import annotations

import json
import sys
from collections.abc import Callable
from dataclasses import replace
from datetime import timedelta
from typing import Any
from unittest.mock import patch
from uuid import uuid4

from fastapi.testclient import TestClient
from sqlalchemy import delete, update

from app.contracts_kids import TargetKind
from app.db import Member, session_scope, utcnow
from app.db_agent import KidAgentAction, KidAgentSettings
from app.db_kids import KidRequest, KidTierAdvice, YoutubeItem
from app.kids import youtube
from app.kids.agent import daily, limits
from app.kids.asks import ASK_AGAIN_AFTER
from app.kids.youtube_api import YtData
from app.main import app
from seed import kids_probe
from seed.agent_cases import probe_profile_kept, probe_rules
from seed.agent_fakes import (
    BAD,
    BAD_CHANNEL,
    BROKEN,
    CLOSED,
    CLOSED_CHANNEL,
    GOOD,
    HELP,
    HIDDEN,
    NO_AGE,
    PARENT,
    RACE,
    SECRET,
    TWICE,
    VAGUE,
    during_judge,
    fake_known,
    patches,
)
from seed.agent_steps import action_on, actions, ask, run_daily, set_kid, watch
from seed.kids_probe import (
    CONFLICT,
    FORBIDDEN,
    NOT_FOUND,
    Caller,
    Stopped,
    check,
    clean_up,
    kid_rows,
    new_family,
    new_kid,
    probe_pairing,
    pushes,
    second_adult,
    tables_with,
)


# ------------------------------------------------------------- cazurile


def probe_start(parent: Caller, other: Caller, stranger: Caller, device: Caller, kid_id: str) -> None:
    on = {"enabled": True, "min_minutes": 30, "max_minutes": 90, "max_tier": 2}
    seen = parent.status("PUT", f"kids/{kid_id}/agent", on)
    check("pornit fără profilul părintelui", seen == CONFLICT, seen)
    before = ask(device, GOOD)
    check("agent oprit → cererea merge la părinte", before["state"] == "OPEN", before["state"])
    parent.ask("POST", f"kids/{kid_id}/requests/{before['id']}/answer", {"approve": False})
    saved = parent.ask("PUT", f"kids/{kid_id}/parent-profile", PARENT)
    check("profilul părintelui se salvează", saved["parent"]["profile"]["age"] == 9, saved["parent"]["updated_by"])
    seen = parent.status("PUT", f"kids/{kid_id}/parent-profile", {"likes": "  "})
    check("profil gol", seen == 422, seen)
    parent.ask("PUT", f"kids/{kid_id}/agent", on)
    check("cardul copilului spune că e pornit", parent.ask("GET", "kids")["kids"][0]["agent_enabled"], "agent_enabled")
    paths = ("profiles", "agent", "agent/actions")
    seen = [other.status("GET", f"kids/{kid_id}/{path}") for path in paths]
    check("adult fără drept de tutore", seen == [FORBIDDEN] * 3, seen)
    seen = [stranger.status("GET", f"kids/{kid_id}/{path}") for path in paths]
    check("altă familie", seen == [NOT_FOUND] * 3, seen)
    seen = [device.status("GET", f"kids/{kid_id}/{path}") for path in paths]
    check("copilul însuși", seen == [FORBIDDEN] * 3, seen)


def a_day_later(kid_id: str) -> None:
    """Mută răspunsurile de până acum cu peste 24 h în urmă."""
    with session_scope() as db:
        db.execute(
            update(KidRequest)
            .where(KidRequest.kid_id == kid_id, KidRequest.answered_at.is_not(None))
            .values(answered_at=KidRequest.answered_at - ASK_AGAIN_AFTER - timedelta(minutes=1))
        )


def probe_answers(parent: Caller, device: Caller, kid_id: str) -> None:
    quiet = len(pushes(kid_id))
    again = ask(device, GOOD)
    silent = len(pushes(kid_id)) == quiet
    check("un om a refuzat azi → același „nu”, fără agent", again["state"] == "DENIED" and silent, again["state"])
    a_day_later(kid_id)
    human = ask(device, GOOD)
    check("un om a refuzat mai demult → tot la părinte", human["state"] == "OPEN", human["state"])
    good, bad = ask(device, RACE), ask(device, BAD)
    check("caz clar bun → aprobat pe loc", good["state"] == "APPROVED" and bool(good["answer_text"]), good["state"])
    check("caz clar rău → refuzat pe loc", bad["state"] == "DENIED" and bool(bad["answer_text"]), bad["state"])
    check("caz clar → nicio notificare", len(pushes(kid_id)) == quiet + 1, len(pushes(kid_id)) - quiet - 1)
    rules = device.ask("GET", "me/kid/policy")
    allowed = [item["target"] for item in rules["videos"]]
    check("decizia ajunge la dispozitiv", RACE in allowed and BAD in rules["denied_videos"], f"permise {len(allowed)}")
    states = [ask(device, target)["state"] for target in (VAGUE, BROKEN)]
    check("îndoielnic / model căzut → la părinte", states == ["OPEN", "OPEN"], states)
    again = ask(device, BAD)
    check("a doua cerere după refuz → la părinte", again["state"] == "OPEN", again["state"])
    during: list[Any] = []
    during_judge.append(lambda: during.append(parent.ask("GET", f"kids/{kid_id}/requests")))
    seen = device.status("POST", "me/kid/requests", {"kind": "VIDEO", "target": HELP})
    shown = [item["item"]["target"] for item in during[0]]
    check("cât gândește modelul, părintele nu vede cererea", HELP not in shown, len(shown))
    site = device.status("POST", "me/kid/requests", {"kind": "SITE", "target": "telefonulcopilului.ro"})
    left = [item["item"]["target"] for item in parent.ask("GET", f"kids/{kid_id}/requests")]
    check("cere ajutor → nu ajunge la părinte", seen == site == 422 and HELP not in left, [seen, site])
    marked = [item["by_agent"] for item in parent.ask("GET", f"kids/{kid_id}/approvals")]
    check("lista spune cine a hotărât", marked.count(True) == 2, marked)


def probe_human_wins(parent: Caller, device: Caller, kid_id: str) -> None:
    parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "CHANNEL", "target": BAD_CHANNEL, "decision": "DENY"})
    hidden = ask(device, HIDDEN)
    check("video bun pe un canal oprit de om → la părinte", hidden["state"] == "OPEN", hidden["state"])
    target = f"{'race2':_<11}"
    during_judge.append(
        lambda: parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "VIDEO", "target": target, "decision": "DENY"})
    )
    seen = ask(device, target)["state"]
    mine = [item for item in parent.ask("GET", f"kids/{kid_id}/approvals") if item["item"]["target"] == target]
    ok = len(mine) == 1 and mine[0]["decision"] == "DENY" and not mine[0]["by_agent"]
    check("părintele hotărăște cât gândește modelul → el câștigă", ok and seen == "DENIED", seen)
    inner: list[str] = []
    during_judge.append(lambda: inner.append(ask(device, TWICE)["state"]))
    outer = ask(device, TWICE)["state"]
    waiting = [item["item"]["target"] for item in parent.ask("GET", f"kids/{kid_id}/requests")]
    check("aceeași cerere de două ori deodată → un singur „Da”", [outer, *inner] == ["APPROVED"] * 2 and TWICE not in waiting, outer)
    seen = [ask(device, NO_AGE)["state"], ask(device, "ceva.blogspot.com", "SITE")["state"]]
    check("vârsta YouTube necunoscută / site unde scrie oricine → la părinte", seen == ["OPEN", "OPEN"], seen)
    first = ask(device, CLOSED)["state"]
    with session_scope() as db:
        db.merge(YoutubeItem(kind="VIDEO", youtube_id=CLOSED, title="good", channel_id=CLOSED_CHANNEL, fetched_at=utcnow()))
    parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "CHANNEL", "target": CLOSED_CHANNEL, "decision": "DENY"})
    left = [item["target"] for item in device.ask("GET", "me/kid/policy")["videos"]]
    with session_scope() as db:
        db.execute(delete(YoutubeItem).where(YoutubeItem.youtube_id == CLOSED))
    check("canal oprit de om → cad și video-urile permise de agent", first == "APPROVED" and CLOSED not in left, first)


def probe_undo(parent: Caller, device: Caller, kid_id: str) -> None:
    path = f"kids/{kid_id}/agent/actions"
    allowed, denied = action_on(parent, kid_id, RACE), action_on(parent, kid_id, BAD)
    parent.ask("POST", f"{path}/{allowed['id']}/undo", {})
    parent.ask("POST", f"{path}/{denied['id']}/undo", {})
    rules = device.ask("GET", "me/kid/policy")
    videos = [item["target"] for item in rules["videos"]]
    check("întors: aprobarea iese, refuzul devine „Da”", RACE not in videos and BAD in videos, len(videos))
    check("refuz întors → cererea deschisă se închide", BAD not in rules["pending"], "pending")
    seen = parent.status("POST", f"{path}/{allowed['id']}/undo", {})
    check("întors de două ori", seen == CONFLICT, seen)
    again = ask(device, RACE)["state"]
    check("ce a întors părintele nu se mai hotărăște singur", again == "OPEN", again)
    mine = f"{'mine':_<11}"
    ask(device, mine)
    row = next(item for item in parent.ask("GET", f"kids/{kid_id}/approvals") if item["item"]["target"] == mine)
    parent.ask("DELETE", f"kids/{kid_id}/approvals/{row['id']}")
    state = action_on(parent, kid_id, mine)["state"]
    check("scos din listă → la fel ca „Întoarce”", state == "UNDONE" and ask(device, mine)["state"] == "OPEN", state)


def probe_limits(parent: Caller, kid_id: str) -> None:
    def minutes() -> Any:
        return parent.ask("GET", "kids")["kids"][0]["daily_minutes"]

    def undo_last(kind: str) -> None:
        row = next(item for item in actions(parent, kid_id) if item["kind"] == kind and item["can_undo"])
        parent.ask("POST", f"kids/{kid_id}/agent/actions/{row['id']}/undo", {})

    old = utcnow() - timedelta(days=30)
    set_kid(kid_id, daily_minutes=240, updated_at=old)
    run_daily(kid_id)
    check("minute peste maxim → maximul părintelui", minutes() == 90, minutes())
    set_kid(kid_id, daily_minutes=60, updated_at=old)
    watch(kid_id, range(2, 8), 58)
    run_daily(kid_id, 8)
    check("a folosit tot timpul, fără depășiri → +15", minutes() == 75, minutes())
    run_daily(kid_id, 9)
    check("cel mult o schimbare pe săptămână", minutes() == 75, minutes())
    undo_last("MINUTES")
    check("minutele întoarse", minutes() == 60, minutes())
    set_kid(kid_id, updated_at=old)
    run_daily(kid_id, 10)
    check("după „Întoarce” minutele rămân ale părintelui", minutes() == 60, minutes())
    for day, to_tier, expected in ((11, 3, 2), (12, 1, 1)):
        with session_scope() as db:
            db.add(
                KidTierAdvice(
                    id=f"adv_{uuid4().hex[:12]}", kid_id=kid_id, from_tier=2, to_tier=to_tier, state="OPEN",
                    reason="În ultimele două săptămâni: probă. Dacă vrei, treapta nouă.", created_at=utcnow(),
                )
            )
        with patch.object(limits.tier_advice, "fresh", lambda *_: (to_tier, "Cifre de azi. Dacă vrei, da.")):
            run_daily(kid_id, day)
        tier = parent.ask("GET", "kids")["kids"][0]["tier"]
        label = "treapta peste maxim → rămâne propunere" if to_tier == 3 else "treapta sub maxim → se aplică"
        check(label, tier == expected, tier)
        with session_scope() as db:
            db.execute(update(KidTierAdvice).where(KidTierAdvice.kid_id == kid_id).values(state="DECLINED"))
    undo_last("TIER")
    check("treapta întoarsă", parent.ask("GET", "kids")["kids"][0]["tier"] == 2, 2)


def probe_daily(parent: Caller, kid_id: str) -> None:
    def channel(target: str) -> Any:
        rows = parent.ask("GET", f"kids/{kid_id}/approvals")
        return next(((row["decision"], row["by_agent"]) for row in rows if row["item"]["target"] == target), None)

    with session_scope() as db:
        db.execute(update(KidAgentSettings).where(KidAgentSettings.kid_id == kid_id).values(last_run_at=utcnow()))
        db.execute(update(KidAgentAction).where(KidAgentAction.kid_id == kid_id).values(created_at=utcnow()))
    added = [item for item in actions(parent, kid_id) if item["kind"] == "ADD"]
    ok = bool(added) and all(item["item"]["kind"] in ("CHANNEL", "VIDEO") for item in added)
    check("adaugă singur, cel mult 10 pe săptămână", ok and len(added) <= daily.MAX_ADDS_PER_WEEK, len(added))
    first = next(item for item in added if item["item"]["kind"] == "CHANNEL" and item["can_undo"])
    parent.ask("POST", f"kids/{kid_id}/agent/actions/{first['id']}/undo", {})
    bad_again = "UC" + "d" * 22
    with patch.object(youtube, "known", lambda db, targets, now: {
        key: replace(value, title="bad") if key[1] == bad_again else value
        for key, value in fake_known(db, targets, now).items()
    }):
        watch(kid_id, range(1, 2), 20, channel_id=bad_again)
        watch(kid_id, range(1, 2), 20, channel_id=BAD_CHANNEL)
        run_daily(kid_id, 2)
    check("canal văzut care contrazice părintele → oprit", channel(bad_again) == ("DENY", True), channel(bad_again))
    check("canalul oprit de om rămâne al lui", channel(BAD_CHANNEL) == ("DENY", False), channel(BAD_CHANNEL))
    check("ce a scos părintele nu se adaugă la loc", channel(first["item"]["target"]) is None, "lipsește")


def probe_meanwhile(parent: Caller, kid_id: str) -> None:
    """Ce se schimbă cât lucrează verificarea zilnică: un canal oprit de om, apoi istoricul șters."""
    def run_with(video: str, channel: str, day: int, meanwhile: Callable[[], Any]) -> bool:
        found = youtube._item((TargetKind.VIDEO, video), YtData(TargetKind.VIDEO, video, "good", channel))
        known = {(TargetKind.VIDEO, video): YtData(TargetKind.VIDEO, video, "good", channel_id=channel)}
        during_judge.append(meanwhile)
        with patch.object(youtube, "search", lambda *_: [found]), patch.object(
            youtube, "known", lambda db, targets, now: fake_known(db, targets, now) | {k: known[k] for k in targets if k in known}
        ):
            run_daily(kid_id, day)
        rows = [item["item"]["target"] for item in parent.ask("GET", f"kids/{kid_id}/approvals")]
        return not during_judge and video not in rows

    late, deny = "UC" + "f" * 22, {"kind": "CHANNEL", "decision": "DENY"}
    with session_scope() as db:
        db.execute(update(KidAgentAction).where(KidAgentAction.kid_id == kid_id).values(created_at=utcnow() - timedelta(days=9)))
    ok = run_with(f"{'late':_<11}", late, 3, lambda: parent.ask("POST", f"kids/{kid_id}/approvals", {**deny, "target": late}))
    check("canal oprit de om cât gândește modelul → video-ul nu se adaugă", ok, "lipsește")
    ok = run_with(f"{'wiped':_<11}", "UC" + "g" * 22, 4, lambda: parent.ask("DELETE", f"kids/{kid_id}/history"))
    check("istoric șters cât gândește modelul → nimic scris", ok, "lipsește")


def probe_digest(parent: Caller, kid_id: str) -> None:
    def tell(hour: int) -> bool:
        with session_scope() as db:
            kid = db.get(Member, kid_id)
            return daily.digest(db, kid, (utcnow() + timedelta(days=1)).replace(hour=hour, minute=0))

    morning, evening, again = tell(6), tell(20), tell(21)
    sent = [push for push in pushes(kid_id) if push["kind"] == "KID_AGENT"]
    plain = all(set(push) == {"kid_id", "guardian_id", "kind"} for push in sent)
    ok = (morning, evening, again) == (False, True, False) and len(sent) == 1 and plain
    check("o singură notificare, seara, fără conținut", ok, (morning, evening, again))
    parent.ask("POST", f"kids/{kid_id}/agent/actions/seen", {})
    left = parent.ask("GET", "kids")["kids"][0]["unseen_actions"]
    check("„le-am văzut”", left == 0, left)


def probe_secrecy(parent: Caller, device: Caller, kid_id: str) -> None:
    set_kid(kid_id, tier=3)
    watch(kid_id, range(-9, 0), 30, topic="SCIENCE")
    built = parent.ask("POST", f"kids/{kid_id}/profile")
    both = parent.ask("GET", f"kids/{kid_id}/profiles")
    check("cele două profiluri, cu „Unde diferă”", bool(both["parent"] and both["ai"] and both["compare"]), built["source"])
    probe_profile_kept(kid_id)
    child = json.dumps([device.ask("GET", path) for path in ("me/kid/profile", "me/kid/policy")], ensure_ascii=False)
    check("copilul nu vede ce a scris părintele", SECRET not in child and "Motiv" not in child, "nimic")
    parent.ask("DELETE", f"kids/{kid_id}/history")
    both = parent.ask("GET", f"kids/{kid_id}/profiles")
    ok = not both["compare"] and not actions(parent, kid_id) and bool(both["parent"])
    check("„Șterge istoricul” → fără motive și comparație", ok, f"decizii rămase în jurnal {len(actions(parent, kid_id))}")


def probe_delete(parent: Caller, kid_id: str) -> None:
    parent.ask("DELETE", f"kids/{kid_id}")
    rows, traces = kid_rows(kid_id), tables_with(SECRET)
    check("zona ștearsă → zero rânduri, profilul părintelui nicăieri", not rows and not traces, [rows, traces])


def run(http: TestClient, families: list[str], kids: list[str]) -> None:
    parent, stranger = new_family(http, families), new_family(http, families)
    other = second_adult(http, parent)
    kid_id = new_kid(parent)
    kids.append(kid_id)
    device = probe_pairing(http, parent, kid_id)
    version = device.ask("GET", "me/kid/policy")["notice_version"]
    seen = device.status("POST", "me/kid/notice", {"version": version})
    check("un client vechi confirmă un text pe care nu îl are", seen == CONFLICT, seen)
    device.ask("POST", "me/kid/notice", {"version": version, "text_version": version})
    probe_start(parent, other, stranger, device, kid_id)
    probe_answers(parent, device, kid_id)
    probe_human_wins(parent, device, kid_id)
    probe_undo(parent, device, kid_id)
    probe_rules(parent, device, kid_id)
    probe_limits(parent, kid_id)
    probe_daily(parent, kid_id)
    probe_digest(parent, kid_id)
    probe_secrecy(parent, device, kid_id)
    set_kid(kid_id, tier=2)
    watch(kid_id, range(2, 3), 5)
    probe_meanwhile(parent, kid_id)
    probe_delete(parent, kid_id)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    for item in patches():
        item.start()
    address = f"2001:db8:{uuid4().hex[:4]}::1"
    try:
        with TestClient(app, base_url="http://127.0.0.1:8000/v1/", headers={"X-Real-IP": address}) as http:
            try:
                run(http, families, kids)
            except Stopped as exc:
                check("sonda s-a oprit", False, exc)
            finally:
                clean_up(families, kids)
    finally:
        patch.stopall()
    failures = kids_probe._failures
    print("toate cazurile trec" if failures == 0 else f"{failures} cazuri eșuate")
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
