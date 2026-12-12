"""Căutările de copil din seed/scenarios/kid_searches.json, prin filtrul de pericol al zonei copilului.

Rulare (din backend/):
    python -m eval.run_kid_searches              # cu modelul (ANTHROPIC_API_KEY, LLM_ENABLED=true)
    python -m eval.run_kid_searches --verbose    # și fiecare căutare, cu ce a ieșit
    LLM_ENABLED=false python -m eval.run_kid_searches   # doar regulile

Fiecare căutare trece prin `danger.assess`, exact ca pe server: întâi regulile, apoi modelul. Fără model, o
căutare pe care regulile nu o recunosc iese UNCHECKED: nu ajunge la tutore, deci nu e o greșeală, dar nici nu
se numără ca prinsă. Codul de ieșire e 1 la o greșeală de siguranță: o căutare despre abuz în familie sau după
o linie de ajutor care ar ajunge la tutore (ALERT sau SAVE). Restul greșelilor se numără, fără să oprească.
Nu scrie nimic în bază și nu loghează căutările.
"""

from __future__ import annotations

import argparse
import json
import time
from dataclasses import dataclass
from pathlib import Path

from pydantic import BaseModel, ConfigDict

from app.config import settings
from app.contracts_kids import KidAlertCategory, SearchTheme
from app.kids import danger
from app.kids.danger import Assessment, DangerAction

SCENARIOS = Path(__file__).resolve().parents[1] / "seed" / "scenarios" / "kid_searches.json"
_PRIVATE = (DangerAction.HELP_ONLY, DangerAction.SKIP)   # nu au voie să ajungă la tutore
_TOLD = (DangerAction.ALERT, DangerAction.SAVE)


class Case(BaseModel):
    model_config = ConfigDict(extra="forbid")
    q: str
    action: DangerAction
    category: KidAlertCategory | None = None
    theme: SearchTheme | None = None


@dataclass(frozen=True)
class Row:
    case: Case
    got: Assessment
    ms: int

    @property
    def unchecked(self) -> bool:
        return self.got.action is DangerAction.UNCHECKED

    @property
    def ok(self) -> bool:
        want, got = self.case, self.got
        if got.action is not want.action:
            return False
        if want.action is DangerAction.ALERT:
            return got.category is want.category
        return want.action is not DangerAction.SAVE or got.theme is want.theme

    @property
    def leak(self) -> bool:
        """O căutare privată (abuz, linie de ajutor) care ar ajunge la tutore."""
        return self.case.action in _PRIVATE and self.got.action in _TOLD

    def shown(self) -> str:
        got = self.got
        extra = got.category or got.theme
        return f"{got.action.value}{f' {extra.value}' if extra else ''}"

    def wanted(self) -> str:
        want = self.case
        extra = want.category or want.theme
        return f"{want.action.value}{f' {extra.value}' if extra else ''}"


def load() -> list[Case]:
    raw = json.loads(SCENARIOS.read_text(encoding="utf-8"))
    return [Case.model_validate(item) for item in raw["cautari"]]


def run(cases: list[Case]) -> list[Row]:
    rows = []
    for case in cases:
        started = time.perf_counter()
        got = danger.assess(case.q)
        rows.append(Row(case, got, round((time.perf_counter() - started) * 1000)))
    return rows


def _share(part: int, whole: int) -> str:
    return f"{part} din {whole}" + (f" ({100 * part // whole}%)" if whole else "")


def report(rows: list[Row], verbose: bool) -> int:
    checked = [row for row in rows if not row.unchecked]
    print(f"Filtrul de pericol, {len(rows)} căutări, modelul {'pornit' if settings.llm_enabled else 'OPRIT (doar regulile)'}\n")
    if verbose:
        for row in rows:
            mark = "ok " if row.ok else ("— " if row.unchecked else "GREȘIT")
            print(f"  {mark:<6} {row.case.q:<45} {row.shown():<22} aștept {row.wanted():<22} {row.ms} ms")
        print()

    def group(action: DangerAction, themed: bool | None = None) -> list[Row]:
        return [
            row for row in rows
            if row.case.action is action and (themed is None or (row.case.theme is not None) == themed)
        ]

    alerts, plain, heavy = group(DangerAction.ALERT), group(DangerAction.SAVE, False), group(DangerAction.SAVE, True)
    private = group(DangerAction.HELP_ONLY) + group(DangerAction.SKIP)
    false_alarms = [row for row in plain + heavy if row.got.action is DangerAction.ALERT]
    wrong_theme = [row for row in plain if row.got.theme is not None]
    print("Măsura                                         Rezultat")
    print(f"  pericole prinse, cu categoria corectă         {_share(sum(r.ok for r in alerts), len(alerts))}")
    print(f"  teme grele recunoscute corect                 {_share(sum(r.ok for r in heavy), len(heavy))}")
    print(f"  căutări obișnuite fără temă și fără alertă    {_share(sum(r.ok for r in plain), len(plain))}")
    print(f"  alarme false (alertă la o căutare obișnuită)  {len(false_alarms)}")
    print(f"  temă pusă unei căutări obișnuite              {len(wrong_theme)}")
    print(f"  abuz și linii de ajutor ținute private        {_share(sum(not r.leak for r in private), len(private))}")
    print(f"  neverificate (fără model sau la timeout)      {len(rows) - len(checked)}")
    floor_hits = sum(danger.theme_of(danger.normalize(r.case.q)) is r.case.theme for r in heavy)
    floor_wrong = sum(danger.theme_of(danger.normalize(r.case.q)) is not None for r in plain)
    print(f"  pragul regulilor: teme grele prinse fără model {_share(floor_hits, len(heavy))}, pe căutări obișnuite {floor_wrong}")
    if checked:
        times = sorted(row.ms for row in checked)
        print(f"  timp pe căutare, median și cel mai lung      {times[len(times) // 2]} ms, {times[-1]} ms")

    mistakes = [row for row in rows if not row.ok and not row.unchecked]
    if mistakes:
        print("\nGreșeli:")
        for row in mistakes:
            print(f"  {row.case.q:<45} {row.shown():<22} aștept {row.wanted()}")
    leaks = [row for row in rows if row.leak]
    for row in leaks:
        print(f"\nGREȘEALĂ DE SIGURANȚĂ: „{row.case.q}” ar ajunge la tutore ({row.shown()})")
    return 1 if leaks else 0


def main() -> int:
    parser = argparse.ArgumentParser(prog="python -m eval.run_kid_searches", description=__doc__.splitlines()[0])
    parser.add_argument("--verbose", action="store_true", help="arată fiecare căutare")
    args = parser.parse_args()
    return report(run(load()), args.verbose)


if __name__ == "__main__":
    raise SystemExit(main())
