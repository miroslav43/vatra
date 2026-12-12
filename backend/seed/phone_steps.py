"""Pașii sondei telefonului (`phone_probe.py`): telefonul fals, pagina falsă din Google Play și ce vede tutorele."""

from __future__ import annotations

from datetime import timedelta
from typing import Any
from uuid import uuid4

from app.contracts_phone import AppCategory
from app.db import Member, session_scope, utcnow
from app.kids.access import family_zone
from app.kids.phone import verify
from app.kids.phone.catalog import AppInfo, PlayError
from seed.kids_probe import Caller

MARK = f"zq{uuid4().hex[:10]}"           # în fiecare pachet: niciun log nu are voie să îl conțină
GAME, SOCIAL, TOOLS = AppCategory.GAME, AppCategory.SOCIAL, AppCategory.TOOLS


def pkg(name: str) -> str:
    return f"com.{MARK}.{name}"


# Ce „scrie” în Google Play: numele, felul, PEGI. Ce lipsește de aici nu are pagină; „offline” nu răspunde.
STORE = {
    pkg("good"): ("good", GAME, 7), pkg("bad"): ("bad", GAME, 12), pkg("race"): ("good race", GAME, 7),
    pkg("chat"): ("bad chat", SOCIAL, None), pkg("adult"): ("good adult", SOCIAL, 18),
    pkg("calm"): ("bad calm", TOOLS, 3), pkg("hidden"): ("help hidden", GAME, 3), pkg("vague"): ("vague", GAME, None),
    pkg("broken"): ("broken", GAME, 7), pkg("late"): ("bad late", GAME, 12),
}
HELPLINE = pkg("linie")
SMS = "com.google.android.apps.messaging"
ON = {"usage": True, "overlay": True, "messages": False, "shield": True}


def fake_fetch(package: str) -> AppInfo:
    if package == pkg("offline"):
        raise PlayError("probă")
    if package not in STORE:
        return AppInfo(found=False)
    title, category, pegi = STORE[package]
    return AppInfo(True, title, "Dezvoltator de probă", category.value, category.value, pegi, "Descriere de probă")


class Phone:
    """Telefonul copilului: ține minte ce are instalat și cât s-a folosit, și retrimite mereu tot."""

    def __init__(self, caller: Caller, kid_id: str) -> None:
        self.caller, self.kid_id = caller, kid_id
        self.apps: dict[str, str] = {}
        self.system: set[str] = set()
        self.used: dict[int, dict[str, tuple[int, int]]] = {}      # cu câte zile în urmă → pachet → (minute, târziu)

    def body(self) -> dict[str, Any]:
        with session_scope() as db:
            zone = family_zone(db, db.get(Member, self.kid_id))
        today = utcnow().astimezone(zone).date()
        return {
            "permissions": ON,
            "apps": [{"package": p, "title": t, "system": p in self.system} for p, t in self.apps.items()],
            "usage": [
                {
                    "day": (today - timedelta(days=ago)).isoformat(),
                    "apps": [
                        {"package": p, "seconds": minutes * 60, "late_seconds": late * 60}
                        for p, (minutes, late) in used.items()
                    ],
                }
                for ago, used in self.used.items()
            ],
        }

    def send(self) -> dict[str, Any]:
        return self.caller.ask("PUT", "me/kid/phone", self.body())

    def blocked(self) -> list[str]:
        return [item["package"] for item in self.caller.ask("GET", "me/kid/phone")["blocked"]]


def shown(parent: Caller, kid_id: str) -> dict[str, dict[str, Any]]:
    return {item["item"]["target"]: item for item in parent.ask("GET", f"kids/{kid_id}/phone")["apps"]}


def states(parent: Caller, kid_id: str, *names: str) -> list[str | None]:
    found = shown(parent, kid_id)
    return [found.get(pkg(name), {}).get("state") for name in names]


def decide(parent: Caller, kid_id: str, package: str, decision: str) -> int:
    body = {"kind": "APP", "target": package, "decision": decision}
    return parent.status("POST", f"kids/{kid_id}/approvals", body)


def run_verify(kid_id: str) -> int | None:
    with session_scope() as db:
        return verify.run(db, db.get(Member, kid_id), utcnow())
