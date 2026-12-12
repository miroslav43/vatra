"""Sonda legăturii părinte–copil (WP-K3): contul copilului, telefonul lui, al doilea tutore și ieșirea din familie.

    python -m seed.family_probe

Rulează lângă API, ca `seed.kids_probe`, și își șterge familiile la final. Cine n-a mai folosit Vatra de 7 zile se
simulează direct în bază, mutând ora ultimei folosiri. Codul de ieșire: 0 dacă toate cazurile trec, 1 altfel.
"""

from __future__ import annotations

import sys
from datetime import timedelta
from typing import Any

import httpx
from sqlalchemy import select, update

from app.contracts_kids import NOTICE_VERSION
from app.db import Device, Member, Outbox, OutboxKind, session_scope, utcnow
from app.db_kids import KidApproval
from seed import kids_probe as base
from seed.accounts_probe import client_address, entered, login, unique_name
from seed.kids_probe import CONFLICT, FORBIDDEN, NOT_FOUND, PIN, SITE, UNAUTHORIZED, WRONG_PIN, Caller, check

PASSWORD, NEW_PASSWORD = "parola copilului", "parola lui nouă"
INVALID, TOO_MANY = 422, 429


def card(parent: Caller, kid_id: str) -> dict[str, Any]:
    return next(kid for kid in parent.ask("GET", "kids")["kids"] if kid["id"] == kid_id)


def pushed(kid_id: str, kind: str) -> int:
    return sum(item["kind"] == kind for item in base.pushes(kid_id))


def family_pushes(member_id: str) -> list[str]:
    with session_scope() as db:
        rows = db.scalars(
            select(Outbox.payload).where(
                Outbox.kind == OutboxKind.FAMILY_PUSH.value, Outbox.payload["member_id"].astext == member_id
            )
        ).all()
    return [row["kind"] for row in rows]


def set_account(parent: Caller, kid_id: str, name: str | None, password: str, logout: bool = False) -> dict[str, Any]:
    body = {"username": name, "password": password, "logout_devices": logout}
    return parent.ask("PUT", f"kids/{kid_id}/account", body)


# ------------------------------------------------------------- contul și telefonul copilului


def probe_kid_account(http: httpx.Client, parent: Caller, other: Caller, kid_id: str) -> tuple[str, Caller]:
    name = unique_name()
    body = {"username": name, "password": PASSWORD}
    refused = other.status("PUT", f"kids/{kid_id}/account", body)
    check("un adult fără drept de tutore nu pune contul", refused == FORBIDDEN, refused)
    nameless = parent.status("PUT", f"kids/{kid_id}/account", {"password": PASSWORD})
    shown = set_account(parent, kid_id, name, PASSWORD)["account_username"]
    check("contul copilului, pus de tutore", nameless == INVALID and shown == name, shown == name)
    phone = entered(http, name, PASSWORD, label="Telefonul de probă")
    labels = [(item["kind"], item["label"]) for item in card(parent, kid_id)["devices"]]
    check("copilul intră pe telefon → același copil", phone.member_id == kid_id, labels)
    check("tutorii află de dispozitivul nou", pushed(kid_id, "KID_DEVICE") == 1, pushed(kid_id, "KID_DEVICE"))
    web = login(http, name, PASSWORD, kind="WEB").status_code
    check("pagina web nu primește copii → 403", web == FORBIDDEN, web)
    own = [
        phone.status("POST", "me/account", body),
        phone.status("POST", "me/account/password", {"current_password": PASSWORD, "new_password": NEW_PASSWORD}),
        phone.status("GET", "me/devices"),
    ]
    check("copilul nu își schimbă singur contul", set(own) == {FORBIDDEN}, own)
    policy = phone.ask("GET", "me/kid/policy")
    check("copilul vede cine îi e tutore", policy["guardians"] == ["Părinte de probă"], policy["guardians"])
    return name, phone


def probe_new_phone(http: httpx.Client, parent: Caller, kid_id: str, name: str, old: Caller) -> None:
    """Problema de la care a pornit totul: telefon nou = același copil, cu tot ce avea."""
    parent.ask("POST", f"kids/{kid_id}/approvals", {"kind": "SITE", "target": SITE, "decision": "ALLOW"})
    old.ask("POST", "me/kid/notice", {"version": NOTICE_VERSION, "text_version": NOTICE_VERSION})
    new = entered(http, name, PASSWORD, label="Telefon nou")
    sites = new.ask("GET", "me/kid/policy")["sites_allowed"]
    kids = len(parent.ask("GET", "kids")["kids"])
    check("telefon nou → aprobările sunt acolo, un singur copil", sites == [SITE] and kids == 1, f"{sites}, copii {kids}")
    (device,) = [item for item in card(parent, kid_id)["devices"] if item["label"] == "Telefonul de probă"]
    parent.ask("DELETE", f"kids/{kid_id}/devices/{device['id']}")
    codes = (old.status("GET", "me/kid/policy"), new.status("GET", "me/kid/policy"))
    check("telefonul vechi, scos de tutore → 401", codes == (UNAUTHORIZED, 200), codes)


def probe_phone_logout(http: httpx.Client, parent: Caller, kid_id: str, name: str) -> None:
    phone = entered(http, name, PASSWORD)
    free = phone.status("POST", "devices/logout", {})
    no_pin = phone.status("POST", "me/kid/logout", {"pin": PIN})
    parent.ask("PUT", f"kids/{kid_id}/settings", {"pin": PIN})
    wrong = phone.status("POST", "me/kid/logout", {"pin": WRONG_PIN})
    check("copilul nu iese singur din cont", (free, no_pin, wrong) == (FORBIDDEN, CONFLICT, FORBIDDEN), (free, no_pin, wrong))
    device = phone.ask("GET", "me/kid/policy")
    pins = (phone.status("POST", "me/kid/pin", {"pin": WRONG_PIN}), phone.status("POST", "me/kid/pin", {"pin": PIN}))
    still = phone.ask("GET", "me/kid/policy")["paused_until"]
    check("PIN-ul verificat singur nu pornește pauza", pins == (FORBIDDEN, 200) and still == device["paused_until"], pins)
    phone.ask("POST", "me/kid/logout", {"pin": PIN})
    after = phone.status("GET", "me/kid/policy")
    check("cu PIN iese, iar tutorii află", after == UNAUTHORIZED and pushed(kid_id, "KID_REMOVED") >= 1, after)
    cleared = parent.ask("PUT", f"kids/{kid_id}/settings", {"clear_pin": True, "display_name": "  Nume nou "})
    check("PIN scos, nume schimbat", not cleared["has_pin"] and cleared["display_name"] == "Nume nou", cleared["has_pin"])


def probe_pin_guessing(http: httpx.Client, parent: Caller, kid_id: str, name: str) -> None:
    """Contul lui îi dă oricâte dispozitive, dar nu și oricâte încercări la PIN."""
    parent.ask("PUT", f"kids/{kid_id}/settings", {"pin": PIN})
    codes: list[int] = []
    for _ in range(7):
        phone = entered(http, name, PASSWORD)
        codes += [phone.status("POST", "me/kid/logout", {"pin": WRONG_PIN}) for _ in range(5)]
    check("PIN ghicit de pe dispozitive noi → 429", codes[0] == FORBIDDEN and codes[-1] == TOO_MANY, codes.count(FORBIDDEN))
    parent.ask("PUT", f"kids/{kid_id}/settings", {"pin": "9753"})
    fresh = entered(http, name, PASSWORD).status("POST", "me/kid/logout", {"pin": "9753"})
    check("PIN nou de la părinte → merge din nou", fresh == 200, fresh)


def probe_password_reset(http: httpx.Client, parent: Caller, kid_id: str, name: str) -> None:
    phone = entered(http, name, PASSWORD)
    set_account(parent, kid_id, None, NEW_PASSWORD, logout=True)
    codes = (phone.status("GET", "me/kid/policy"), login(http, name, PASSWORD).status_code)
    again = login(http, name, NEW_PASSWORD).status_code
    check("parolă nouă de la tutore: cea veche nu mai merge", (*codes, again) == (UNAUTHORIZED, INVALID, 200), (*codes, again))


def probe_preview(http: httpx.Client, parent: Caller, kid_id: str) -> None:
    started = Caller(http).ask("POST", "pair/start", {"kind": "BROWSER", "label": "Chrome pe Windows"})
    seen = parent.ask("POST", f"kids/{kid_id}/devices/preview", {"code": started["code"]})
    unknown = parent.status("POST", f"kids/{kid_id}/devices/preview", {"code": "ZZZZZZ"})
    waiting = Caller(http).ask("POST", "pair/poll", {"poll_secret": started["poll_secret"]})["state"]
    ok = seen["label"] == "Chrome pe Windows" and unknown == NOT_FOUND and waiting == "PENDING"
    check("codul arată ce dispozitiv e, fără să-l conecteze", ok, (seen["label"], unknown, waiting))


def probe_ask_again(parent: Caller, phone: Caller) -> None:
    kid_id = phone.member_id
    body = {"kind": "SITE", "target": "refuzat.example.org"}
    first = phone.ask("POST", "me/kid/requests", body)
    parent.ask("POST", f"kids/{kid_id}/requests/{first['id']}/answer", {"approve": False})
    before = pushed(kid_id, "KID_REQUEST")
    again = phone.ask("POST", "me/kid/requests", body)
    quiet = pushed(kid_id, "KID_REQUEST") == before
    check("cerere refuzată, trimisă din nou → „nu”, fără notificare", again["state"] == "DENIED" and quiet, again["state"])


# ------------------------------------------------------------- tutorii


def probe_second_guardian(parent: Caller, other: Caller, kid_id: str) -> None:
    pending = parent.ask("POST", f"kids/{kid_id}/guardians", {"member_id": other.member_id})["pending_guardians"]
    hidden = (other.status("GET", f"kids/{kid_id}/history"), len(other.ask("GET", "kids")["kids"]))
    check("propus ca tutore: nu vede nimic până nu acceptă", len(pending) == 1 and hidden == (FORBIDDEN, 0), hidden)
    offers = other.ask("GET", "kids")["offers"]
    check("propunerea ajunge la el", len(offers) == 1 and "KID_OFFER" in family_pushes(other.member_id), len(offers))
    other.ask("DELETE", f"kids/{kid_id}/guardian-offer")
    late = other.status("POST", f"kids/{kid_id}/guardian-offer", {"consent_version": 1})
    check("refuzată → nu se mai poate accepta", late == NOT_FOUND, late)
    parent.ask("POST", f"kids/{kid_id}/guardians", {"member_id": other.member_id})
    names = [item["display_name"] for item in other.ask("POST", f"kids/{kid_id}/guardian-offer", {"consent_version": 1})["guardians"]]
    check("acceptată → doi tutori, primul află", len(names) == 2 and "KID_GUARDIANS" in family_pushes(parent.member_id), names)


def probe_leaving(parent: Caller, other: Caller, kid_id: str) -> None:
    """Cine pleacă nu lasă copilul fără tutore și nu ia cu el deciziile luate."""
    other.ask("POST", f"kids/{kid_id}/approvals", {"kind": "SITE", "target": "pastrat.example.org", "decision": "DENY"})
    elder = other.status("PATCH", "me", {"role": "ELDER"})
    check("un tutore nu trece pe „bunic”", elder == CONFLICT, elder)
    other.ask("POST", "me/leave", {})
    with session_scope() as db:
        owner = db.scalar(
            select(KidApproval.decided_by).where(KidApproval.kid_id == kid_id, KidApproval.target == "pastrat.example.org")
        )
    check("tutorele pleacă → decizia lui trece la celălalt", owner == parent.member_id, owner == parent.member_id)
    gone, alone = other.status("GET", "me/family"), parent.status("POST", "me/leave", {})
    check("el iese (401); ultimul tutore nu poate (409)", (gone, alone) == (UNAUTHORIZED, CONFLICT), (gone, alone))


# ------------------------------------------------------------- familia


def probe_family(http: httpx.Client, parent: Caller, stranger: Caller, kid_id: str) -> None:
    path = f"families/{parent.family_id}/invites"
    code = parent.ask("POST", path, {"role": "ELDER", "display_name": "Bunica de probă"})["code"]
    listed = [item["code"] for item in parent.ask("GET", path)]
    foreign = (stranger.status("GET", path), stranger.status("DELETE", f"{path}/{code}"))
    parent.ask("DELETE", f"{path}/{code}")
    dead = Caller(http).status("POST", f"invites/{code}/accept", {})
    check("invitația se vede și se anulează", listed == [code] and dead == NOT_FOUND, dead)
    check("invitațiile altei familii → 403", foreign == (FORBIDDEN, FORBIDDEN), foreign)

    code = parent.ask("POST", path, {"role": "ELDER", "display_name": "Bunica de probă"})["code"]
    elder = Caller(http, Caller(http).ask("POST", f"invites/{code}/accept", {}))
    check("adulții află că a intrat cineva", "FAMILY_JOINED" in family_pushes(parent.member_id), "FAMILY_JOINED")
    renamed = elder.ask("PATCH", "me", {"display_name": "Mama mare"})["display_name"]
    last = parent.status("PATCH", "me", {"role": "ELDER"})
    check("nume schimbat; singurul adult rămâne adult", renamed == "Mama mare" and last == CONFLICT, (renamed, last))
    target = f"families/{parent.family_id}/members/{elder.member_id}"
    alone, granted = elder.status("PATCH", "me", {"role": "ADULT"}), parent.ask("POST", f"{target}/adult")["role"]
    back = elder.ask("PATCH", "me", {"role": "ELDER"})["role"]
    roles = (alone, granted, back)
    check("rolul de „adult” îl dă doar un adult", roles == (FORBIDDEN, "ADULT", "ELDER"), roles)
    active, by_elder = parent.status("DELETE", target), elder.status("DELETE", target)
    check("un om activ nu poate fi dat afară", (active, by_elder) == (CONFLICT, FORBIDDEN), (active, by_elder))
    elder.ask("POST", "devices/logout", {})
    out = parent.status("DELETE", target)
    check("cine s-a deconectat azi nu e un profil părăsit", out == CONFLICT, out)
    with session_scope() as db:
        long_ago = utcnow() - timedelta(days=8)
        db.execute(update(Member).where(Member.id == elder.member_id).values(created_at=long_ago))
        db.execute(
            update(Device).where(Device.member_id == elder.member_id).values(last_seen_at=long_ago, created_at=long_ago)
        )
    parent.ask("DELETE", target)
    members = {item["id"]: item["has_phone"] for item in parent.ask("GET", "me/family")["members"]}
    check("nefolosit de 7 zile → se poate scoate", elder.member_id not in members, len(members))
    kid = parent.status("DELETE", f"families/{parent.family_id}/members/{kid_id}")
    check("copilul se scoate doar din „Copiii mei”", kid == CONFLICT, kid)


def probe_phone_flag(parent: Caller, kid_id: str) -> None:
    lonely = base.new_kid(parent)
    members = {item["id"]: item["has_phone"] for item in parent.ask("GET", "me/family")["members"]}
    seen = (members[lonely], members[kid_id], members[parent.member_id])
    check("copilul fără telefon se deosebește de ceilalți", seen == (False, True, True), seen)
    parent.ask("DELETE", f"kids/{lonely}")


def probe_bad_request(parent: Caller, http: httpx.Client) -> None:
    body = {"username": unique_name(), "password": "secretul-meu", "altceva": 1}
    response = http.post("account/login", json=body)
    text = response.json()["detail"]
    ok = response.status_code == INVALID and isinstance(text, str) and "secretul-meu" not in response.text
    check("422 în română, fără valorile trimise", ok, response.json().get("fields"))


def probe_delete_kid(http: httpx.Client, parent: Caller, kid_id: str, name: str) -> None:
    phone = entered(http, name, NEW_PASSWORD)
    parent.ask("DELETE", f"kids/{kid_id}")
    codes = (phone.status("GET", "me/family"), login(http, name, NEW_PASSWORD).status_code)
    rows = base.kid_rows(kid_id)
    check("copil scos: telefonul 401, contul dispare", codes == (UNAUTHORIZED, INVALID) and not rows, (codes, rows))


def run(http: httpx.Client, families: list[str], kids: list[str]) -> None:
    parent, stranger = base.new_family(http, families), base.new_family(http, families)
    other = base.second_adult(http, parent)
    kid_id = base.new_kid(parent)
    kids.append(kid_id)
    name, phone = probe_kid_account(http, parent, other, kid_id)
    probe_new_phone(http, parent, kid_id, name, phone)
    probe_phone_logout(http, parent, kid_id, name)
    probe_pin_guessing(http, parent, kid_id, name)
    probe_password_reset(http, parent, kid_id, name)
    probe_preview(http, parent, kid_id)
    probe_ask_again(parent, entered(http, name, NEW_PASSWORD))
    probe_second_guardian(parent, other, kid_id)
    probe_leaving(parent, other, kid_id)
    probe_family(http, parent, stranger, kid_id)
    probe_phone_flag(parent, kid_id)
    probe_bad_request(parent, http)
    probe_delete_kid(http, parent, kid_id, name)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    with httpx.Client(base_url=base.BASE_URL, timeout=base.TIMEOUT_S, headers=client_address()) as http:
        try:
            run(http, families, kids)
        except (base.Stopped, httpx.HTTPError) as exc:
            check("sonda s-a oprit", False, exc if isinstance(exc, base.Stopped) else type(exc).__name__)
        finally:
            base.clean_up(families, kids)
    return base.verdict()


if __name__ == "__main__":
    sys.exit(main())
