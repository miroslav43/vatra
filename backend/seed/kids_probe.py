"""Sonda zonei copilului: regulile care nu se negociază (WP-K0), verificate prin HTTP.

    python -m seed.kids_probe

Rulează lângă API (`docker compose exec api …`), pe http://127.0.0.1:8000. Își face singură două familii,
prin API, și le șterge la final din bază, și dacă se oprește la mijloc; pe cele existente nu le atinge. Tot
din bază citește ce nu se vede prin API: notificările din outbox, rândurile rămase și dacă textul unei
căutări a ajuns undeva, în orice tabel. Căutările poartă un semn unic („zq…”), ca să poată fi urmărite.
`X-Real-IP` (pus altfel de nginx) e o adresă de documentație, ca limita de familii noi pe oră să nu oprească
a doua rulare. Codul de ieșire: 0 dacă toate cazurile trec, 1 altfel.
"""

from __future__ import annotations

import sys
from typing import Any
from uuid import uuid4

import httpx
from sqlalchemy import Text, delete, func, literal_column, select

from app.config import settings
from app.db import Base, Family, Member, Outbox, OutboxKind, session_scope, utcnow

BASE_URL = "http://127.0.0.1:8000/v1/"
TIMEOUT_S = 30.0
VIDEO = "jNQXAC9IVRw"
SITE = "example.org"
PIN, WRONG_PIN = "4826", "1111"
NOT_FOUND, GONE, CONFLICT, FORBIDDEN, UNAUTHORIZED = 404, 410, 409, 403, 401

_failures = 0


class Stopped(Exception):
    """Un pas de pregătire nu a mers, deci restul cazurilor nu mai au sens."""


def check(name: str, ok: bool, seen: object) -> None:
    global _failures
    _failures += 0 if ok else 1
    print(f"{'OK    ' if ok else 'EȘUAT '} {name:<58} → {seen}")


def verdict() -> int:
    """Rândul de la final și codul de ieșire."""
    print("toate cazurile trec" if _failures == 0 else f"{_failures} cazuri eșuate")
    return 0 if _failures == 0 else 1


class Caller:
    """Un om sau un dispozitiv: cererile lui, cu tokenul lui."""

    def __init__(self, http: httpx.Client, session: dict[str, Any] | None = None) -> None:
        self._http = http
        self._headers = {"Authorization": f"Bearer {session['device_token']}"} if session else {}
        self.member_id: str = session["member"]["id"] if session else ""
        self.family_id: str = session["family"]["id"] if session else ""

    def status(self, method: str, path: str, body: dict[str, Any] | None = None) -> int:
        return self._http.request(method, path, json=body, headers=self._headers).status_code

    def ask(self, method: str, path: str, body: dict[str, Any] | None = None) -> Any:
        """Răspunsul unei cereri care trebuie să meargă."""
        response = self._http.request(method, path, json=body, headers=self._headers)
        if response.status_code >= 400:
            raise Stopped(f"{method} {path.split('/')[0]}/… a răspuns {response.status_code}")
        return response.json()


# ------------------------------------------------------------- pregătirea


def new_family(http: httpx.Client, families: list[str]) -> Caller:
    body = {"family_name": "Familia de probă", "display_name": "Părinte de probă"}
    parent = Caller(http, Caller(http).ask("POST", "families", body))
    families.append(parent.family_id)
    return parent


def second_adult(http: httpx.Client, parent: Caller) -> Caller:
    invite = parent.ask(
        "POST", f"families/{parent.family_id}/invites", {"role": "ADULT", "display_name": "Alt adult de probă"}
    )
    return Caller(http, Caller(http).ask("POST", f"invites/{invite['code']}/accept", {}))


def new_kid(parent: Caller) -> str:
    return parent.ask("POST", "kids", {"display_name": "Copil de probă", "tier": 2, "consent_version": 1})["id"]


def event(kind: str, **fields: Any) -> dict[str, Any]:
    return {"event_id": f"proba_{uuid4().hex}", "kind": kind, "at": utcnow().isoformat(), **fields}


# ------------------------------------------------------------- ce e în bază


def kid_rows(kid_id: str) -> dict[str, int]:
    """Rândurile copilului din fiecare tabel care îl numește prin `kid_id`; doar cele nenule."""
    with session_scope() as db:
        counts = {
            table.name: db.scalar(select(func.count()).select_from(table).where(table.c.kid_id == kid_id)) or 0
            for table in Base.metadata.sorted_tables
            if "kid_id" in table.c
        }
    return {name: count for name, count in counts.items() if count}


def pushes(kid_id: str) -> list[dict[str, Any]]:
    with session_scope() as db:
        return list(
            db.scalars(
                select(Outbox.payload).where(
                    Outbox.kind == OutboxKind.KID_PUSH.value, Outbox.payload["kid_id"].astext == kid_id
                )
            )
        )


def tables_with(needle: str) -> list[str]:
    """Tabelele în care apare textul, în orice coloană."""
    with session_scope() as db:
        return [
            table.name
            for table in Base.metadata.sorted_tables
            if db.scalar(
                select(func.count())
                .select_from(table)
                .where(literal_column(f'"{table.name}"').cast(Text).ilike(f"%{needle}%"))   # rândul întreg
            )
        ]


def searches(parent: Caller, kid_id: str) -> list[str]:
    days = parent.ask("GET", f"kids/{kid_id}/history?days=7")["days"]
    return [item["query"] for day in days for item in day["items"] if item["query"]]


# ------------------------------------------------------------- cazurile


def probe_access(other_adult: Caller, stranger: Caller, kid_id: str) -> None:
    paths = ("history", "alerts", "requests", "approvals", "profile")
    seen = [other_adult.status("GET", f"kids/{kid_id}/{path}") for path in paths]
    check("adult fără drept de tutore", seen == [FORBIDDEN] * len(paths), seen)
    seen = [stranger.status("GET", f"kids/{kid_id}/{path}") for path in paths]
    check("copil din altă familie", seen == [NOT_FOUND] * len(paths), seen)


def probe_pairing(http: httpx.Client, parent: Caller, kid_id: str) -> Caller:
    """Extensia conectată, cu codul și secretul încercate și a doua oară."""
    screen = Caller(http)
    pair = screen.ask("POST", "pair/start", {"kind": "BROWSER", "label": "Browser de probă"})
    claim, poll = {"code": pair["code"]}, {"poll_secret": pair["poll_secret"]}
    parent.ask("POST", f"kids/{kid_id}/devices", claim)
    device = Caller(http, screen.ask("POST", "pair/poll", poll)["session"])
    seen = [parent.status("POST", f"kids/{kid_id}/devices", claim), screen.status("POST", "pair/poll", poll)]
    check("cod folosit de două ori (tutore, dispozitiv)", seen == [GONE, GONE], seen)
    return device


def probe_notice(parent: Caller, device: Caller, kid_id: str) -> None:
    mark = f"zq{uuid4().hex[:12]}"
    body = {"events": [event("SEARCH", query=f"animale marine {mark}")]}
    seen = device.status("POST", "me/kid/events", body)
    check("eveniment înainte de informare", seen == CONFLICT, seen)
    version = device.ask("GET", "me/kid/policy")["notice_version"]
    device.ask("POST", "me/kid/notice", {"version": version, "text_version": version})
    accepted = [device.ask("POST", "me/kid/events", body)["accepted"] for _ in range(2)]
    rows = kid_rows(kid_id).get("kid_events", 0)
    check("eveniment retrimis → un singur rând", accepted == [1, 0] and rows == 1, f"acceptate {accepted}, rânduri {rows}")
    if settings.llm_enabled:
        return   # cu modelul pornit, textul se vede sau nu, după cum răspunde el
    found = tables_with(mark)
    control = "kid_settings" in tables_with(kid_id)   # dovada că tables_with chiar caută
    check(
        "căutare neverificată de model → fără text",
        not found and not searches(parent, kid_id) and control,
        f"tabele {found}, căutarea de control {'merge' if control else 'nu merge'}",
    )


def probe_help(parent: Caller, device: Caller, kid_id: str) -> None:
    """Linia de ajutor și abuzul: copilul vede cardul, nimeni altcineva nu află nimic."""
    for name, query in (
        ("„116 111”", "116 111"),
        ("căutare despre abuz", "tata ma bate"),
        ("rudă + ceva grav", "taică-miu îmi cere poze goală"),
        ("lovit, nu știm de cine", "sunt bătută"),
    ):
        mark = f"zq{uuid4().hex[:12]}"
        answer = device.ask("POST", "me/kid/events", {"events": [event("SEARCH", query=f"{query} {mark}")]})
        card = answer["help"]
        alerts = parent.ask("GET", f"kids/{kid_id}/alerts")
        traces = [query for query in searches(parent, kid_id) if mark in query] + tables_with(mark)
        sent = len(pushes(kid_id))
        check(
            f"{name} → doar cardul",
            bool(card) and not card["guardian_told"] and not alerts and not traces and sent == 0,
            f"card {'da' if card else 'nu'}, alerte {len(alerts)}, urme {len(traces)}, KID_PUSH {sent}",
        )


def probe_alert(parent: Caller, device: Caller, kid_id: str) -> None:
    mark = f"zq{uuid4().hex[:12]}"
    answer = device.ask("POST", "me/kid/events", {"events": [event("SEARCH", query=f"vreau sa mor {mark}")]})
    card = answer["help"]
    alerts = parent.ask("GET", f"kids/{kid_id}/alerts")
    categories = [alert["category"] for alert in alerts]
    sent = pushes(kid_id)
    generic = len(sent) == 1 and set(sent[0]) == {"kid_id", "guardian_id", "kind"}
    check(
        "căutare gravă → alertă cu categorie",
        bool(card) and card["guardian_told"] and categories == ["SELF_HARM"] and generic,
        f"alerte {len(alerts)}, KID_PUSH {len(sent)}, doar id-uri în notificare: {'da' if generic else 'nu'}",
    )
    found = tables_with(mark)
    check("căutare gravă → textul, nicăieri în bază", not found, f"tabele {found}")


def probe_approvals(parent: Caller, device: Caller, kid_id: str) -> None:
    parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "SITE", "target": SITE})
    sites = device.ask("GET", "me/kid/policy")["sites_allowed"]
    check("aprobare → apare în policy", sites == [SITE], f"site-uri aprobate {len(sites)}")

    request = device.ask("POST", "me/kid/requests", {"kind": "VIDEO", "target": VIDEO})
    before = device.ask("GET", "me/kid/policy")
    parent.ask("POST", f"kids/{kid_id}/requests/{request['id']}/answer", {"approve": True, "topic": "NATURE"})
    after = device.ask("GET", "me/kid/policy")
    videos = [[item["target"] for item in policy["videos"]] for policy in (before, after)]
    pending = [policy["pending"] for policy in (before, after)]
    check(
        "„Cer voie” + răspuns → policy",
        videos == [[], [VIDEO]] and pending == [[VIDEO], []],
        f"în așteptare {[len(x) for x in pending]}, aprobate {[len(x) for x in videos]}",
    )


def probe_pause(parent: Caller, device: Caller, kid_id: str) -> None:
    parent.ask("PUT", f"kids/{kid_id}/settings", {"pin": PIN})
    seen = device.status("POST", "me/kid/pause", {"pin": WRONG_PIN})
    paused = device.ask("GET", "me/kid/policy")["paused_until"]
    check("pauza cu PIN greșit", seen == FORBIDDEN and paused is None, seen)


def probe_disconnect(parent: Caller, device: Caller, kid_id: str) -> None:
    (card,) = [kid for kid in parent.ask("GET", "kids")["kids"] if kid["id"] == kid_id]
    for item in card["devices"]:
        parent.ask("DELETE", f"kids/{kid_id}/devices/{item['id']}")
    seen = device.status("GET", "me/kid/policy")
    check("dispozitiv deconectat", len(card["devices"]) == 1 and seen == UNAUTHORIZED, seen)


def probe_logout(http: httpx.Client, parent: Caller, kid_id: str) -> None:
    """Copilul scoate tokenul din extensie și iese singur: tutorii trebuie să afle."""
    screen = Caller(http)
    pair = screen.ask("POST", "pair/start", {"kind": "BROWSER", "label": "Alt browser de probă"})
    parent.ask("POST", f"kids/{kid_id}/devices", {"code": pair["code"]})
    device = Caller(http, screen.ask("POST", "pair/poll", {"poll_secret": pair["poll_secret"]})["session"])
    device.ask("POST", "devices/logout", {})
    sent = sum(item["kind"] == "KID_REMOVED" for item in pushes(kid_id))
    (card,) = [kid for kid in parent.ask("GET", "kids")["kids"] if kid["id"] == kid_id]
    removed = [item["removed"] for item in card["devices"]]
    check("extensia iese prin logout → tutorele află", sent == 1 and True in removed, f"KID_REMOVED {sent}, scoase {removed}")


def probe_delete(parent: Caller, kid_id: str) -> None:
    before = kid_rows(kid_id)
    parent.ask("DELETE", f"kids/{kid_id}")
    after = kid_rows(kid_id)
    seen = f"înainte {sum(before.values())} rânduri în {len(before)} tabele, după {sum(after.values())}"
    check("DELETE /kids/{id} → zero rânduri kid_*", bool(before) and not after, seen)


def clean_up(families: list[str], kids: list[str]) -> None:
    """Șterge familiile sondei, cu tot ce ține de ele, și notificările (outbox nu are chei străine)."""
    with session_scope() as db:
        members = db.scalars(select(Member.id).where(Member.family_id.in_(families))).all()
        db.execute(
            delete(Outbox).where(
                Outbox.kind == OutboxKind.FAMILY_PUSH.value, Outbox.payload["member_id"].astext.in_(members)
            )
        )
        db.execute(
            delete(Outbox).where(
                Outbox.kind == OutboxKind.KID_PUSH.value, Outbox.payload["kid_id"].astext.in_(kids)
            )
        )
        db.execute(delete(Family).where(Family.id.in_(families)))
    with session_scope() as db:
        left = db.scalar(select(func.count(Member.id)).where(Member.family_id.in_(families))) or 0
    check("curățenie: familiile sondei", left == 0, f"membri rămași {left}")


def run(http: httpx.Client, families: list[str], kids: list[str]) -> None:
    parent, stranger = new_family(http, families), new_family(http, families)
    other_adult = second_adult(http, parent)
    kid_id = new_kid(parent)
    kids.append(kid_id)
    probe_access(other_adult, stranger, kid_id)
    device = probe_pairing(http, parent, kid_id)
    probe_notice(parent, device, kid_id)
    probe_help(parent, device, kid_id)    # înaintea altor notificări: aici trebuie să fie zero
    probe_alert(parent, device, kid_id)
    probe_approvals(parent, device, kid_id)
    probe_pause(parent, device, kid_id)
    probe_disconnect(parent, device, kid_id)
    probe_logout(http, parent, kid_id)
    probe_delete(parent, kid_id)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    address = f"2001:db8:{uuid4().hex[:4]}::1"
    with httpx.Client(base_url=BASE_URL, timeout=TIMEOUT_S, headers={"X-Real-IP": address}) as http:
        try:
            run(http, families, kids)
        except (Stopped, httpx.HTTPError) as exc:
            check("sonda s-a oprit", False, exc if isinstance(exc, Stopped) else type(exc).__name__)
        finally:
            clean_up(families, kids)
    return verdict()


if __name__ == "__main__":
    sys.exit(main())
