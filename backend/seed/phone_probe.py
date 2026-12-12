"""Sonda telefonului copilului: regulile care nu se negociază despre aplicații (WP-K2), cu Google Play și model false.

    python -m seed.phone_probe

Rulează în containerul api, pe baza lui, dar aplicația pornește în procesul sondei, ca Google Play și modelul să poată fi
înlocuite: numele fals al aplicației spune ce ar răspunde modelul (`agent_fakes.py`). Își face familiile prin API și le
șterge la final. Verificarea mesajelor are sonda ei; aici se vede doar cine o poate porni. Codul de ieșire: 0 sau 1.
"""

from __future__ import annotations

import json
import logging
import sys
from datetime import timedelta
from unittest.mock import patch
from uuid import uuid4

from fastapi.testclient import TestClient
from sqlalchemy import delete, func, select, update

from app.db import Member, session_scope, utcnow
from app.db_agent import KidAgentSettings
from app.db_phone import AppItem, KidApp, KidAppUsage
from app.kids.agent import daily
from app.kids.phone import catalog, verify
from app.kids.youtube_api import TtlCache
from app.main import app
from app.worker import kids_job
from seed import kids_probe
from seed.agent_fakes import PARENT, during_judge, patches
from seed.agent_steps import actions, ask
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
    probe_pairing,
    pushes,
    second_adult,
    tables_with,
)
from seed.phone_steps import HELPLINE, MARK, SMS, Phone, decide, fake_fetch, pkg, run_verify, shown, states

REFUSED = 422


class _Logs(logging.Handler):
    def __init__(self) -> None:
        super().__init__()
        self.lines: list[str] = []

    def emit(self, record: logging.LogRecord) -> None:
        self.lines.append(record.getMessage())


# ------------------------------------------------------------- cazurile


def probe_before_notice(parent: Caller, phone: Phone, screen: Caller) -> None:
    phone.apps = {pkg("good"): "Joc bun"}
    seen = [screen.status(method, "me/kid/phone", phone.body()) for method in ("GET", "PUT")]
    message = {"app": pkg("chat"), "sender": "Cineva", "signs": ["SECRET"], "messages": ["text"]}
    seen.append(screen.status("POST", "me/kid/messages", message))
    check("browserul copilului nu e telefon", seen == [FORBIDDEN] * 3, seen)
    decide(parent, phone.kid_id, pkg("altul"), "DENY")
    seen = phone.caller.status("PUT", "me/kid/phone", phone.body())
    rows = kid_rows(phone.kid_id)
    ok = seen == CONFLICT and "kid_apps" not in rows and phone.blocked() == [pkg("altul")]
    check("înainte de informare: nu se salvează nimic, dar ce e oprit se știe", ok, [seen, len(phone.blocked())])
    version = phone.caller.ask("GET", "me/kid/policy")["notice_version"]
    phone.caller.ask("POST", "me/kid/notice", {"version": version, "text_version": version})


def probe_access(parent: Caller, other: Caller, stranger: Caller, phone: Phone) -> None:
    path, on = f"kids/{phone.kid_id}/phone", {"enabled": True, "consent_version": 1}
    for name, caller, expected in (
        ("copilul însuși", phone.caller, FORBIDDEN), ("adult fără drept de tutore", other, FORBIDDEN),
        ("altă familie", stranger, NOT_FOUND),
    ):
        seen = [caller.status("GET", path), caller.status("PUT", f"{path}/messages", on)]
        check(f"{name}: aplicațiile și mesajele", seen == [expected] * 2, seen)
    before = phone.caller.ask("GET", "me/kid/phone")["messages_enabled"]
    parent.ask("PUT", f"{path}/messages", on)
    after = phone.caller.ask("GET", "me/kid/phone")["messages_enabled"]
    check("verificarea mesajelor: oprită la început, o pornește tutorele", (before, after) == (False, True), [before, after])


def probe_report(parent: Caller, phone: Phone) -> None:
    kid_id, good, bad = phone.kid_id, pkg("good"), pkg("bad")
    phone.apps |= {bad: "Alt joc", HELPLINE: "Telefonul Copilului", SMS: "Mesaje"}
    phone.used = {0: {good: (30, 5), bad: (10, 0), HELPLINE: (7, 0)}, 2: {good: (60, 0)}, 9: {good: (99, 0)}}
    phone.send()
    phone.used[-1] = phone.used.pop(9)
    phone.send()
    found = shown(parent, kid_id)
    minutes = [found[good][key] for key in ("minutes_today", "minutes_week", "late_minutes_week")]
    ok = minutes == [30, 90, 5] and found[bad]["minutes_week"] == 10
    check("raport retrimis → minutele se înlocuiesc, zilele greșite se sar", ok, minutes)
    check("agent oprit → aplicațiile se văd, neverificate", states(parent, kid_id, "good", "bad") == ["NEW"] * 2, len(found))
    with session_scope() as db:
        traces = db.scalar(select(func.count()).select_from(KidAppUsage).where(KidAppUsage.package == HELPLINE))
    check("aplicația de ajutor nu apare, nici cu minute", HELPLINE not in found and traces == 0, traces)
    seen = phone.caller.status("POST", "me/kid/requests", {"kind": "APP", "target": HELPLINE})
    waiting = parent.ask("GET", f"kids/{kid_id}/requests")
    check("„Cer voie” pentru ea → nu ajunge la tutore", seen == REFUSED and not waiting, [seen, len(waiting)])
    seen = [decide(parent, kid_id, package, "DENY") for package in (SMS, "ro.vatra", "nu e pachet")]
    check("aplicație a telefonului, Vatra sau un nume greșit → nu se opresc", seen == [REFUSED] * 3, seen)
    check("mesajele SMS nu apar, fiindcă nu au minute", SMS not in found, len(found))


def probe_verify(parent: Caller, phone: Phone) -> None:
    kid_id = phone.kid_id
    check("agent oprit → nu se verifică nimic", run_verify(kid_id) is None, None)
    parent.ask("PUT", f"kids/{kid_id}/parent-profile", PARENT)
    parent.ask("PUT", f"kids/{kid_id}/agent", {"enabled": True, "max_tier": 2})
    phone.apps |= {
        pkg(name): f"Aplicația {name}"
        for name in ("chat", "adult", "calm", "hidden", "vague", "broken", "offline", "lateral", "fabrica")
    }
    phone.system = {pkg("fabrica")}
    phone.send()
    hidden = pkg("hidden") not in shown(parent, kid_id)
    run_verify(kid_id)
    found = shown(parent, kid_id)
    seen = states(parent, kid_id, "good", "calm", "fabrica")
    decided = [item["item"]["target"] for item in parent.ask("GET", f"kids/{kid_id}/approvals")]
    quiet = not {pkg("good"), pkg("calm"), pkg("fabrica")} & set(decided)
    check("bună / unealtă PEGI 3 / venită cu telefonul → în regulă, fără decizie", seen == ["OK"] * 3 and quiet, seen)
    bad = found[pkg("bad")]
    ok = (bad["state"], bad["by_agent"], bool(bad["reason"])) == ("BLOCKED", True, True) and pkg("bad") in phone.blocked()
    check("joc clar nepotrivit → oprit, cu motiv, și ajunge la telefon", ok, bad["state"])
    seen = states(parent, kid_id, "chat", "adult", "lateral", "vague")
    ok = seen == ["CHECK", "BLOCKED", "CHECK", "CHECK"] and bool(found[pkg("chat")]["reason"])
    check("rețea socială → la părinte; PEGI 18 → oprită; fără pagină sau nesigur → la părinte", ok, seen)
    in_base = [name for name in tables_with(pkg("hidden")) if name != "app_items"]
    ok = hidden and pkg("hidden") not in found and in_base == ["kid_apps"]
    check("ajutor recunoscut de model → nu se vede nici înainte, nici după", ok, in_base)
    with session_scope() as db:
        left = set(db.scalars(select(KidApp.package).where(KidApp.kid_id == kid_id, KidApp.state == "NEW")))
        saved = db.get(AppItem, pkg("offline"))
    ok = left == {pkg("broken"), pkg("offline")} and saved is None and not left & {*phone.blocked()}
    check("model sau Google Play căzut → rămâne neverificată și deschisă", ok, len(left))
    with patch.object(verify, "_rest", TtlCache(ttl_s=0, max_items=1)):
        run_verify(kid_id)
        run_verify(kid_id)
    with session_scope() as db:
        seen = db.get(KidApp, (kid_id, pkg("broken"))).state
    check("model fără răspuns de trei ori → la părinte", seen == "CHECK", seen)
    order = [item["state"] for item in parent.ask("GET", f"kids/{kid_id}/phone")["apps"]]
    ok = order == sorted(order, key=lambda state: {"CHECK": 0, "BLOCKED": 1}.get(state, 2))
    check("de verificat întâi, apoi oprite", ok, order)


def probe_requests(parent: Caller, phone: Phone) -> None:
    kid_id, before = phone.kid_id, len(pushes(phone.kid_id))
    asked = ask(phone.caller, pkg("bad"), "APP")
    again = ask(phone.caller, pkg("bad"), "APP")
    pending = phone.caller.ask("GET", "me/kid/phone")["pending"]
    sent = len(pushes(kid_id)) - before
    ok = asked["state"] == "OPEN" and again["id"] == asked["id"] and pending == [pkg("bad")] and sent == 1
    check("„Cer voie” pentru o aplicație oprită → la părinte, o dată", ok, asked["state"])
    row = next(item for item in actions(parent, kid_id) if item["item"]["target"] == pkg("bad"))
    parent.ask("POST", f"kids/{kid_id}/agent/actions/{row['id']}/undo", {})
    state, left = shown(parent, kid_id)[pkg("bad")], phone.caller.ask("GET", "me/kid/phone")
    ok = state["state"] == "ALLOWED" and not state["by_agent"] and pkg("bad") not in [b["package"] for b in left["blocked"]]
    check("„Întoarce” → lăsată de părinte, cererea închisă", ok and not left["pending"], state["state"])


def probe_human_wins(parent: Caller, phone: Phone) -> None:
    kid_id = phone.kid_id
    decide(parent, kid_id, pkg("vague"), "DENY")
    parent.ask("PUT", f"kids/{kid_id}/parent-profile", PARENT | {"age": 10})
    seen = states(parent, kid_id, "good", "chat", "bad", "vague", "adult")
    ok = seen == ["NEW", "NEW", "ALLOWED", "BLOCKED", "BLOCKED"]
    check("profil nou → se verifică din nou doar ce a judecat agentul", ok, seen)
    run_verify(kid_id)
    seen = states(parent, kid_id, "good", "chat", "bad", "vague")
    check("ce a hotărât sau a întors un om rămâne", seen == ["OK", "CHECK", "ALLOWED", "BLOCKED"], seen)
    phone.apps |= {pkg("late"): "Joc târziu"}
    phone.send()
    during_judge.append(lambda: decide(parent, kid_id, pkg("late"), "ALLOW"))
    run_verify(kid_id)
    seen, mine = states(parent, kid_id, "late"), shown(parent, kid_id)[pkg("late")]["by_agent"]
    check("părintele hotărăște cât gândește modelul → el câștigă", seen == ["ALLOWED"] and not mine, seen)
    phone.apps |= {pkg("race"): "Joc de cursă"}
    phone.send()
    off, on = ({"enabled": value, "max_tier": 2} for value in (False, True))
    during_judge.append(lambda: parent.ask("PUT", f"kids/{kid_id}/agent", off))
    run_verify(kid_id)
    seen = states(parent, kid_id, "race")
    check("agentul oprit cât gândește modelul → nimic scris", seen == ["NEW"], seen)
    parent.ask("PUT", f"kids/{kid_id}/agent", on)


def probe_uninstalled(parent: Caller, phone: Phone) -> None:
    kid_id, gone = phone.kid_id, {name: phone.apps.pop(pkg(name)) for name in ("adult", "calm")}
    phone.send()
    seen = states(parent, kid_id, "adult", "calm")
    check("dezinstalată → apare doar dacă e oprită", seen == ["BLOCKED", None], seen)
    phone.apps |= {pkg(name): title for name, title in gone.items()}
    phone.send()
    seen = states(parent, kid_id, "adult")
    check("oprită și instalată din nou → rămâne oprită", seen == ["BLOCKED"] and pkg("adult") in phone.blocked(), seen)


def probe_pause(parent: Caller, phone: Phone) -> None:
    parent.ask("PUT", f"kids/{phone.kid_id}/settings", {"pin": kids_probe.PIN})
    phone.caller.ask("POST", "me/kid/pause", {"pin": kids_probe.PIN})
    phone.used[0] = {pkg("good"): (200, 0)}
    paused = phone.send()
    spent = shown(parent, phone.kid_id)[pkg("good")]["minutes_today"]
    phone.caller.ask("DELETE", "me/kid/pause")
    phone.used[0] = {pkg("good"): (45, 5)}
    check("„Pauză pentru adulți” → nimic oprit, nimic salvat", not paused["blocked"] and spent == 30, spent)


def probe_digest(kid_id: str) -> None:
    run_verify(kid_id)      # agentul abia pornit le-a pus pe toate la verificat din nou
    with session_scope() as db:
        db.execute(update(KidAgentSettings).where(KidAgentSettings.kid_id == kid_id).values(last_digest_at=None))
    evening = (utcnow() + timedelta(days=1)).replace(hour=20, minute=0)
    seen = []
    with patch.object(daily.ledger, "unseen", lambda *_, **__: 0):
        for later in (0, 1):
            with session_scope() as db:
                seen.append(daily.digest(db, db.get(Member, kid_id), evening + timedelta(days=later)))
    check("doar aplicații de verificat → o notificare seara, nu și a doua zi", seen == [True, False], seen)


def probe_profile(parent: Caller, phone: Phone) -> None:
    """Copilul are doar telefon: niciun eveniment de pe YouTube."""
    kid_id = phone.kid_id
    phone.send()
    built = parent.ask("POST", f"kids/{kid_id}/profile")
    facts = {fact["id"]: fact["text"] for fact in built["content"]["facts"]}
    ok = {"phone_games", "phone_late", "phone_top"} <= set(facts) and "Telefonul Copilului" not in json.dumps(built)
    check("doar cu telefon → are profil, cu cifrele telefonului", ok and "kid_events" not in kid_rows(kid_id), sorted(facts))


def probe_cleared(parent: Caller, phone: Phone) -> None:
    kid_id, good = phone.kid_id, pkg("good")
    parent.ask("DELETE", f"kids/{kid_id}/history")
    phone.send()
    found = shown(parent, kid_id)
    spent = [found[good][key] for key in ("minutes_today", "minutes_week", "late_minutes_week")]
    reasons = [item["reason"] for item in found.values() if item["reason"]]
    with session_scope() as db:
        named = db.scalar(
            select(func.count())
            .select_from(KidAppUsage)
            .where(KidAppUsage.kid_id == kid_id, KidAppUsage.package.contains(MARK))
        )
    check("istoric șters → minutele nu se întorc la retrimitere", spent == [0, 0, 0] and not named and not reasons, spent)
    phone.used[0] = {good: (57, 5)}
    phone.send()
    spent = shown(parent, kid_id)[good]["minutes_today"]
    check("… iar ce urmează se numără de la zero", spent == 12, spent)


def probe_old(phone: Phone) -> None:
    """Curățenia zilnică: minutele vechi și aplicațiile scoase de mult, dar nu și cele oprite."""
    kid_id, gone, kept = phone.kid_id, pkg("calm"), pkg("adult")
    old = utcnow() - timedelta(days=40)
    for name in ("calm", "adult"):
        phone.apps.pop(pkg(name))
    phone.send()
    with session_scope() as db:
        db.execute(update(KidApp).where(KidApp.kid_id == kid_id).values(first_seen_at=old))
        device_id = db.scalar(select(KidAppUsage.device_id).where(KidAppUsage.kid_id == kid_id).limit(1))
        db.add(KidAppUsage(kid_id=kid_id, device_id=device_id, day=old.date(), package=gone, seconds=60))
    with session_scope() as db:
        kids_job._drop_old_traces(db, utcnow() - timedelta(days=30), utcnow())
    with session_scope() as db:
        left = [db.get(KidApp, (kid_id, package)) is not None for package in (gone, kept)]
        days = db.scalar(select(func.min(KidAppUsage.day)).where(KidAppUsage.kid_id == kid_id))
    check("curățenia la 30 de zile", left == [False, True] and days > old.date(), left)


def run(http: TestClient, families: list[str], kids: list[str]) -> None:
    parent, stranger = new_family(http, families), new_family(http, families)
    other = second_adult(http, parent)
    invite = parent.ask(
        "POST", f"families/{parent.family_id}/invites", {"role": "MINOR", "display_name": "Copil de probă"}
    )
    child = Caller(http, Caller(http).ask("POST", f"invites/{invite['code']}/accept", {}))
    kids.append(child.member_id)
    parent.ask("POST", f"kids/{child.member_id}/claim", {"tier": 2, "consent_version": 1})
    phone = Phone(child, child.member_id)
    probe_before_notice(parent, phone, probe_pairing(http, parent, phone.kid_id))
    probe_access(parent, other, stranger, phone)
    probe_report(parent, phone)
    probe_verify(parent, phone)
    probe_requests(parent, phone)
    probe_human_wins(parent, phone)
    probe_uninstalled(parent, phone)
    probe_pause(parent, phone)
    probe_digest(phone.kid_id)
    probe_profile(parent, phone)
    probe_cleared(parent, phone)
    probe_old(phone)
    parent.ask("DELETE", f"kids/{phone.kid_id}")
    rows = kid_rows(phone.kid_id)
    check("zona ștearsă → zero rânduri", not rows, rows)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    logs = _Logs()
    logging.getLogger("vatra").addHandler(logs)
    for item in [*patches(), patch.object(catalog, "fetch", fake_fetch)]:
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
                with session_scope() as db:
                    db.execute(delete(AppItem).where(AppItem.package.contains(MARK)))
    finally:
        patch.stopall()
    leaked = [line for line in logs.lines if MARK in line or "Telefonul Copilului" in line]
    check("niciun nume de aplicație în log", bool(logs.lines) and not leaked, f"{len(logs.lines)} rânduri")
    failures = kids_probe._failures
    print("toate cazurile trec" if failures == 0 else f"{failures} cazuri eșuate")
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
