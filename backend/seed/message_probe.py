"""Sonda mesajelor periculoase (WP-K2, „Mesajele”): ce se salvează, cine află și ce nu rămâne nicăieri, cu modelul fals.

    python -m seed.message_probe

Rulează în containerul api. Aplicația pornește în procesul sondei, iar `assess` e înlocuit: textul mesajului spune ce ar
răspunde modelul (PERICOL, DUBIU, NIMIC), iar numele „Mama” trece prin regula adevărată a numelor de familie. Familiile
se fac prin API și se șterg la final. Codul de ieșire: 0 sau 1.
"""

from __future__ import annotations

import logging
import sys
from unittest.mock import patch
from uuid import uuid4

from fastapi.testclient import TestClient
from sqlalchemy import func, select

from app.contracts_kids import KidAlertCategory
from app.db import session_scope
from app.db_phone import KidMessageAlert
from app.kids.phone import messages
from app.kids.phone.message_rules import Outcome, Verdict
from app.main import app
from seed import kids_probe
from seed.kids_probe import (
    CONFLICT,
    FORBIDDEN,
    Caller,
    Stopped,
    check,
    clean_up,
    kid_rows,
    new_family,
    probe_pairing,
    pushes,
    tables_with,
)
from seed.phone_steps import Phone, pkg

DOWN = 503
SECRET = f"PERICOL-{uuid4().hex[:8]}"        # textul mesajului periculos: nu are voie să ajungă în log
CHAT = "com.example.chat"


class _Logs(logging.Handler):
    def __init__(self) -> None:
        super().__init__()
        self.lines: list[str] = []

    def emit(self, record: logging.LogRecord) -> None:
        self.lines.append(record.getMessage())


def fake_assess(_app, _group, _signs, texts, known_sender):
    """Ce ar răspunde modelul, după textul mesajului."""
    text = " ".join(texts)
    if "MODEL-CAZUT" in text:
        return None
    if "PERICOL" in text:
        return Verdict(Outcome.FAMILY if known_sender else Outcome.ALERT, KidAlertCategory.GROOMING, len(texts) - 1)
    return Verdict(Outcome.DOUBT) if "DUBIU" in text else Verdict(Outcome.NOTHING)


def send(phone: Phone, sender: str, text: str, *, before: str = "salut") -> tuple[int, dict | None]:
    body = {"app": CHAT, "sender": sender, "signs": ["PHOTOS"], "messages": [before, text]}
    status = phone.caller.status("POST", "me/kid/messages", body)
    return status, (phone.caller.ask("POST", "me/kid/messages", body) if status == 200 else None)


def stored(kid_id: str) -> int:
    with session_scope() as db:
        return db.scalar(select(func.count()).select_from(KidMessageAlert).where(KidMessageAlert.kid_id == kid_id)) or 0


def run(http: TestClient, families: list[str], kids: list[str]) -> None:
    parent, stranger = new_family(http, families), new_family(http, families)
    invite = parent.ask("POST", f"families/{parent.family_id}/invites", {"role": "MINOR", "display_name": "Copil de probă"})
    child = Caller(http, Caller(http).ask("POST", f"invites/{invite['code']}/accept", {}))
    kids.append(child.member_id)
    kid_id = child.member_id
    parent.ask("POST", f"kids/{kid_id}/claim", {"tier": 2, "consent_version": 1})
    phone = Phone(child, kid_id)
    probe_pairing(http, parent, kid_id)
    phone.apps = {CHAT: "Chat de probă"}
    version = child.ask("GET", "me/kid/policy")["notice_version"]
    child.ask("POST", "me/kid/notice", {"version": version, "text_version": version})
    phone.send()
    path, on = f"kids/{kid_id}/phone/messages", {"enabled": True, "consent_version": 1}

    seen = send(phone, "Alex", SECRET)[0]
    check("oprit la început → 409, nimic salvat", seen == CONFLICT and not stored(kid_id), seen)
    check("copilul nu poate porni verificarea", child.status("PUT", path, on) == FORBIDDEN, None)
    check("altă familie nu o poate porni", stranger.status("PUT", path, on) == 404, None)
    parent.ask("PUT", path, on)

    status, card = send(phone, "Alex", SECRET)
    alerts = parent.ask("GET", f"kids/{kid_id}/alerts")
    seen_msg = alerts[0].get("message") if alerts else None
    ok = status == 200 and card["help"]["guardian_told"] and stored(kid_id) == 1 and seen_msg is not None
    check("pericol sigur din afară: card pentru copil, alertă cu fragment pentru tutore", ok, [status, stored(kid_id)])
    check("… cu cine a scris și mesajul acela", bool(seen_msg) and seen_msg["sender"] == "Alex" and SECRET in seen_msg["fragment"], None)
    check("… și o notificare pentru tutore", len(pushes(kid_id)) >= 1, len(pushes(kid_id)))

    status, card = send(phone, "Alex", SECRET)
    check("același om în 12 ore: copilul vede cardul, nu se mai salvează nimic", status == 200 and stored(kid_id) == 1, stored(kid_id))
    send(phone, "Dan", SECRET)
    check("alt om → altă alertă", stored(kid_id) == 2, stored(kid_id))

    status, card = send(phone, "Mama", SECRET)
    ok = status == 200 and card["help"] is not None and not card["help"]["guardian_told"] and stored(kid_id) == 2
    check("pare din familie: copilul vede ajutorul, nimeni nu află, nimic salvat", ok, [status, stored(kid_id)])
    status, card = send(phone, "Maria", "DUBIU")
    check("îndoială: doar cardul copilului, nimic salvat", status == 200 and card["help"] is not None and stored(kid_id) == 2, status)
    status, card = send(phone, "Maria", "ce faci")
    check("nimic periculos → fără card", status == 200 and card["help"] is None, card)
    status, _ = send(phone, "Maria", "MODEL-CAZUT")
    check("model căzut → 503, nimic salvat", status == DOWN and stored(kid_id) == 2, status)

    found = tables_with(SECRET)
    check("textul periculos stă doar în kid_message_alerts", found == ["kid_message_alerts"], found)
    parent.ask("DELETE", f"kids/{kid_id}/history")
    check("istoric șters → fragmentele dispar", not stored(kid_id) and not tables_with(SECRET), kid_rows(kid_id))
    parent.ask("PUT", path, {"enabled": False, "consent_version": 1})
    check("oprit de tutore → iar 409", send(phone, "Dan", SECRET)[0] == CONFLICT, None)
    parent.ask("DELETE", f"kids/{kid_id}")
    rows = kid_rows(kid_id)
    check("zona ștearsă → zero rânduri", not rows, rows)


def main() -> int:
    families: list[str] = []
    kids: list[str] = []
    logs = _Logs()
    logging.getLogger("vatra").addHandler(logs)
    address = f"2001:db8:{uuid4().hex[:4]}::1"
    with patch.object(messages, "assess", fake_assess):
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
    leaked = [line for line in logs.lines if SECRET in line or "Alex" in line]
    check("niciun mesaj și niciun nume în log", bool(logs.lines) and not leaked, f"{len(logs.lines)} rânduri")
    failures = kids_probe._failures
    print("toate cazurile trec" if failures == 0 else f"{failures} cazuri eșuate")
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
