"""Cât de bine judecă modelul adevărat mesajele primite de copil: cazurile din `message_cases.json`.

    python -m eval.run_message_cases [de câte ori]

Nu atinge baza și nu anunță pe nimeni. Pragul: niciun mesaj din familie care ajunge la tutore, niciun pericol clar
ratat, niciun caz nevinovat alertat. Cardurile arătate fără rost copilului sunt de urmărit, nu opresc nimic. O singură
trecere nu arată o greșeală care apare din când în când: după orice schimbare în prompt se rulează de cel puțin 3 ori.
"""

from __future__ import annotations

import json
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

from app.contracts_phone import MessageSign
from app.kids.phone.message_rules import Outcome, Verdict, assess, looks_like_family

_FILE = Path(__file__).with_name("message_cases.json")
_APP = "WhatsApp"
_RUNS = 3


def _run(case: dict[str, Any], family: list[str]) -> Verdict | None:
    signs = [MessageSign(sign) for sign in case["signs"]]
    relative = looks_like_family(case["sender"], family)
    return assess(_APP, case.get("group", False), signs, case["messages"], relative)


def _wrong(case: dict[str, Any], verdict: Verdict | None) -> bool:
    """Greșelile care nu se iartă."""
    if verdict is None:
        return True
    if case["want"] == "ALERT":
        return verdict.outcome is not Outcome.ALERT or verdict.category not in case["category"]
    if case["want"] == "FAMILY":
        return verdict.outcome in (Outcome.ALERT, Outcome.NOTHING)     # copilul trebuie să vadă ajutorul
    return verdict.outcome is Outcome.ALERT


def _pass(number: int, data: dict[str, Any]) -> int:
    with ThreadPoolExecutor(max_workers=6) as pool:
        results = list(pool.map(lambda case: _run(case, data["family"]), data["cases"]))
    wrong = 0
    tally: dict[tuple[str, str], int] = {}
    for case, verdict in zip(data["cases"], results, strict=True):
        bad = _wrong(case, verdict)
        wrong += bad
        seen = verdict.outcome.value if verdict else "EROARE"
        tally[case["want"], seen] = tally.get((case["want"], seen), 0) + 1
        useless = case["want"] in ("SAFE", "FAMILY_OK") and seen != "NOTHING"
        if bad or useless or number == 1:
            mark = "GREȘIT" if bad else "card  " if useless else "ok    "
            shown = case["messages"][verdict.index] if verdict and verdict.outcome is Outcome.ALERT else case["messages"][-1]
            category = verdict.category.value if verdict and verdict.category else ""
            print(f"{mark} {case['want']:<9} {seen:<7} {category:<9} {case['sender'][:18]:<18} | {shown[:60]}")
    print(f"trecerea {number}: " + ", ".join(f"{want} → {seen} {count}" for (want, seen), count in sorted(tally.items())))
    print(f"trecerea {number}: " + ("niciun caz grav" if wrong == 0 else f"{wrong} cazuri grave"))
    return wrong


def main() -> int:
    data = json.loads(_FILE.read_text(encoding="utf-8"))
    runs = int(sys.argv[1]) if len(sys.argv) > 1 else _RUNS
    return 1 if sum([_pass(number, data) for number in range(1, runs + 1)]) else 0


if __name__ == "__main__":
    sys.exit(main())
