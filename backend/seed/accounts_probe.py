"""Sonda conturilor (WP-K2): intrarea cu nume și parolă, recuperarea și dispozitivele, verificate prin HTTP.

    python -m seed.accounts_probe

Rulează lângă API, ca `seed.kids_probe`, de la care ia pregătirea și curățenia: își face singură familiile și
le șterge la final; pe cele existente nu le atinge. Codul de ieșire: 0 dacă toate cazurile trec, 1 altfel.
"""

from __future__ import annotations

import sys
from typing import Any
from uuid import uuid4

import httpx
from sqlalchemy import select

from app.db import session_scope
from app.db_accounts import Account
from seed import kids_probe as base
from seed.kids_probe import CONFLICT, FORBIDDEN, NOT_FOUND, UNAUTHORIZED, Caller, check

INVALID, TOO_MANY = 422, 429
PASSWORD, NEW_PASSWORD, THIRD_PASSWORD = "o parolă bună", "altă parolă bună", "a treia parolă"


def unique_name() -> str:
    return f"proba-{uuid4().hex[:12]}"


def client_address() -> dict[str, str]:
    """O adresă de documentație nouă: greșelile dintr-un caz nu blochează cazurile următoare."""
    return {"X-Real-IP": f"2001:db8:{uuid4().hex[:4]}::1"}


def post(http: httpx.Client, path: str, body: dict[str, Any], headers: dict[str, str] | None = None) -> httpx.Response:
    return http.post(path, json=body, headers=headers or client_address())


def login(http: httpx.Client, name: str, password: str, **more: Any) -> httpx.Response:
    return post(http, "account/login", {"username": name, "password": password, **more})


def entered(http: httpx.Client, name: str, password: str, **more: Any) -> Caller:
    response = login(http, name, password, **more)
    if response.status_code != 200:
        raise base.Stopped(f"account/login a răspuns {response.status_code}")
    return Caller(http, response.json())


# ------------------------------------------------------------- cazurile


def probe_create(parent: Caller, other: Caller) -> tuple[str, str]:
    """Contul părintelui; întoarce numele și codul de recuperare."""
    name = unique_name()
    body = {"username": f"  {name.upper()} ", "password": PASSWORD}
    weak = [
        parent.status("POST", "me/account", {"username": "ab", "password": PASSWORD}),
        parent.status("POST", "me/account", {"username": "nume cu spații", "password": PASSWORD}),
        parent.status("POST", "me/account", {"username": name, "password": "scurt"}),
        parent.status("POST", "me/account", {"username": name, "password": name}),
    ]
    check("nume sau parolă slabă → 422", set(weak) == {INVALID}, weak)
    created = parent.ask("POST", "me/account", body)
    check("contul se face, cu litere mici", created["username"] == name, f"cod {len(created['recovery_code'])} caractere")
    again = parent.status("POST", "me/account", {"username": unique_name(), "password": PASSWORD})
    taken = other.status("POST", "me/account", body)
    check("al doilea cont, nume luat → 409", (again, taken) == (CONFLICT, CONFLICT), (again, taken))
    with session_scope() as db:
        row = db.scalars(select(Account).where(Account.username == name)).one()
        stored = f"{row.password_hash} {row.recovery_hash}"
    hidden = PASSWORD not in stored and created["recovery_code"].replace("-", "") not in stored
    check("parola și codul, doar ca hash în bază", hidden, stored.split("$")[0])
    return name, created["recovery_code"]


def probe_login(http: httpx.Client, parent: Caller, name: str) -> None:
    phone = entered(http, f" {name.capitalize()} ", PASSWORD, label="Telefon nou")
    check("telefon nou → același membru", phone.member_id == parent.member_id, phone.member_id == parent.member_id)
    wrong, unknown = login(http, name, "altceva de tot"), login(http, unique_name(), PASSWORD)
    same = (wrong.status_code, wrong.json()) == (unknown.status_code, unknown.json())
    check("parolă greșită = nume inexistent", same and wrong.status_code == INVALID, (wrong.status_code, unknown.status_code))
    tv = login(http, name, PASSWORD, kind="TV").status_code
    check("un adult nu intră pe TV-ul copilului → 403", tv == FORBIDDEN, tv)
    page = entered(http, name, PASSWORD, kind="WEB")
    check("pagina web primește contul", page.status("GET", "inbox") == 200, page.member_id == parent.member_id)


def probe_devices(http: httpx.Client, parent: Caller, stranger: Caller, name: str) -> None:
    phone = entered(http, name, PASSWORD, label="Telefon pierdut")
    mine = parent.ask("GET", "me/devices")
    (lost,) = [item for item in mine if item["label"] == "Telefon pierdut"]
    (current,) = [item for item in mine if item["current"]]
    foreign = stranger.status("DELETE", f"me/devices/{lost['id']}")
    own = parent.status("DELETE", f"me/devices/{current['id']}")
    check("dispozitivul altuia → 404, cel de acum → 409", (foreign, own) == (NOT_FOUND, CONFLICT), (foreign, own))
    parent.ask("DELETE", f"me/devices/{lost['id']}")
    after = phone.status("GET", "me/family")
    check("telefonul pierdut, deconectat → 401", after == UNAUTHORIZED, after)


def probe_password(http: httpx.Client, parent: Caller, name: str, code: str) -> str:
    """Întoarce codul de recuperare venit cu parola nouă."""
    phone = entered(http, name, PASSWORD)
    change = {"current_password": "nu e asta", "new_password": NEW_PASSWORD, "logout_others": True}
    refused = parent.status("POST", "me/account/password", change)
    fresh = parent.ask("POST", "me/account/password", {**change, "current_password": PASSWORD})["recovery_code"]
    old, new = login(http, name, PASSWORD).status_code, login(http, name, NEW_PASSWORD).status_code
    check("parola se schimbă doar cu cea de acum", (refused, old, new) == (FORBIDDEN, INVALID, 200), (refused, old, new))
    others, me = phone.status("GET", "me/family"), parent.status("GET", "me/family")
    check("„deconectează celelalte”: ele 401, eu rămân", (others, me) == (UNAUTHORIZED, 200), (others, me))
    stale = post(http, "account/recover", {"username": name, "recovery_code": code, "new_password": THIRD_PASSWORD})
    check("parola nouă anulează codul vechi", stale.status_code == INVALID and fresh != code, stale.status_code)
    return fresh


def probe_recovery(http: httpx.Client, parent: Caller, name: str, code: str) -> None:
    body = {"username": name, "recovery_code": "AAAA-BBBB-CCCC-DDDD", "new_password": THIRD_PASSWORD, "logout_others": True}
    wrong = post(http, "account/recover", body).status_code
    good = post(http, "account/recover", {**body, "recovery_code": f" {code.lower()} "})
    if good.status_code != 200:
        raise base.Stopped(f"account/recover a răspuns {good.status_code}")
    session, fresh = Caller(http, good.json()["session"]), good.json()["recovery_code"]
    check("codul dă parolă nouă, același om", (wrong, session.member_id) == (INVALID, parent.member_id), wrong)
    again = post(http, "account/recover", {**body, "recovery_code": code}).status_code
    check("codul folosit nu mai merge, vine altul", again == INVALID and fresh != code, again)
    old = parent.status("GET", "me/family")
    check("telefonul vechi iese la recuperare → 401", old == UNAUTHORIZED, old)
    renewed = session.ask("POST", "me/account/recovery-code", {"current_password": THIRD_PASSWORD})["recovery_code"]
    stale = post(http, "account/recover", {**body, "recovery_code": fresh}).status_code
    check("codul reînnoit îl anulează pe cel vechi", stale == INVALID and renewed != fresh, stale)


def probe_limits(http: httpx.Client, name: str) -> None:
    here = client_address()
    body = {"username": unique_name(), "password": "greșită, oricum"}
    codes = [post(http, "account/login", body, here).status_code for _ in range(11)]
    check("multe greșeli din același loc → 429", codes[:10] == [INVALID] * 10 and codes[10] == TOO_MANY, codes[-2:])
    elsewhere = login(http, name, THIRD_PASSWORD).status_code
    check("din alt loc, contul bun intră în continuare", elsewhere == 200, elsewhere)
    target = {"username": unique_name(), "password": "greșită, oricum"}
    spread = [post(http, "account/login", target).status_code for _ in range(21)]
    check("același nume, din multe locuri → 429", spread[-1] == TOO_MANY and spread[-2] == INVALID, spread[-2:])


def run(http: httpx.Client, families: list[str]) -> None:
    parent, stranger = base.new_family(http, families), base.new_family(http, families)
    other_adult = base.second_adult(http, parent)
    name, code = probe_create(parent, other_adult)
    probe_login(http, parent, name)
    probe_devices(http, parent, stranger, name)
    probe_recovery(http, parent, name, probe_password(http, parent, name, code))
    probe_limits(http, name)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    with httpx.Client(base_url=base.BASE_URL, timeout=base.TIMEOUT_S, headers=client_address()) as http:
        try:
            run(http, families)
        except (base.Stopped, httpx.HTTPError) as exc:
            check("sonda s-a oprit", False, exc if isinstance(exc, base.Stopped) else type(exc).__name__)
        finally:
            base.clean_up(families, kids)
    return base.verdict()


if __name__ == "__main__":
    sys.exit(main())
