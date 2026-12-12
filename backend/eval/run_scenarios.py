"""Rulează scenariile de demo și afișează tabelul și măsurile din specificație.

Rulare (din backend/):
    LLM_ENABLED=false python -m eval.run_scenarios          # doar regulile de rezervă
    python -m eval.run_scenarios --no-calls                 # doar mesajele (cu model)

Mesajele (seed/scenarios/messages.json) trec prin `check_message`, ca în F2. Apelurile
(seed/scenarios/calls/*.json) sunt simulate replică cu replică: Apeluri (ultimele 6) →
dovezi → Verificator → Judecător → praguri, ca în F1. Codul de ieșire e 1 dacă un
scenariu nu are riscul așteptat.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import logging
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Literal

from pydantic import BaseModel, ConfigDict

from app.companions import rules, thresholds
from app.companions.calls import analyze_call, window_text
from app.companions.call_session import merge_by_pattern
from app.companions.evidence import filter_findings
from app.companions.judge import judge
from app.companions.pipeline import check_message
from app.companions.verifier import external_evidence, verify
from app.config import settings
from app.contracts import Risk

SCENARIOS_DIR = Path(__file__).resolve().parents[1] / "seed" / "scenarios"
CALL_EXPECTED: dict[str, Risk] = {
    "bank_fraud": Risk.HIGH,
    "bank_legit": Risk.NONE,
    "relative_in_trouble": Risk.HIGH,
}


class Scenario(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str
    descriere: str
    text: str
    sender: str | None
    expected_risk: Risk


class CallLine(BaseModel):
    model_config = ConfigDict(extra="forbid")
    t: float
    speaker: Literal["other", "elder", "unknown"]
    text: str


@dataclass(frozen=True)
class Row:
    name: str
    expected: Risk
    got: Risk
    detail: str
    latency_ms: int

    @property
    def ok(self) -> bool:
        return self.expected == self.got


def load_messages() -> list[Scenario]:
    raw = json.loads((SCENARIOS_DIR / "messages.json").read_text(encoding="utf-8"))
    return [Scenario.model_validate(item) for item in raw["scenarii"]]


def load_call(name: str) -> list[CallLine]:
    raw = json.loads((SCENARIOS_DIR / "calls" / f"{name}.json").read_text(encoding="utf-8"))
    return [CallLine.model_validate(item) for item in raw]


async def run_messages(subject: str) -> list[Row]:
    rows: list[Row] = []
    for scenario in load_messages():
        started = time.perf_counter()
        response = await check_message(subject, scenario.text, scenario.sender)
        latency = int((time.perf_counter() - started) * 1000)
        patterns = ",".join(p.value for p in response.patterns) or "-"
        rows.append(Row(scenario.id, scenario.expected_risk, response.risk, patterns, latency))
    return rows


async def _call_step(window: list[tuple[str, str]]) -> Risk:
    analyzed = window_text(window)
    # ca în call_session: regulile deterministe sunt pragul minim sub constatările modelului
    findings = merge_by_pattern(
        filter_findings([*await analyze_call(window), *rules.detect_segments(window)], analyzed)
    )
    base = thresholds.risk_from_findings(findings)
    if base == Risk.NONE:
        return Risk.NONE
    report = await verify(analyzed, None, findings)
    judgement = await judge(findings, report)
    strong = {f.pattern for f in thresholds.counted(findings) if f.confidence >= thresholds.WARN_SOFT}
    return thresholds.combine_risk(
        base, judgement.risk, distinct_patterns=len(strong), external_evidence=external_evidence(report)
    )


async def run_call(name: str, expected: Risk) -> Row:
    started = time.perf_counter()
    segments: list[tuple[str, str]] = []
    worst, first_at = Risk.NONE, {}
    for line in load_call(name):
        segments = [*segments, (line.speaker, line.text)]
        risk = await _call_step(segments[-6:])
        if thresholds.risk_rank(risk) > thresholds.risk_rank(worst):
            worst = risk
        if risk != Risk.NONE and risk not in first_at:
            first_at = {**first_at, risk: line.t}
    latency = int((time.perf_counter() - started) * 1000)
    detail = " ".join(f"{r.value}@{t:g}s" for r, t in first_at.items()) or "-"
    return Row(name, expected, worst, detail, latency)


def print_table(title: str, rows: list[Row]) -> None:
    print(f"\n{title}")
    print(f"{'scenariu':<22} {'așteptat':<8} {'obținut':<8} {'ok':<3} {'ms':>6}  detalii")
    print("-" * 96)
    for row in rows:
        mark = "da" if row.ok else "NU"
        print(f"{row.name:<22} {row.expected.value:<8} {row.got.value:<8} {mark:<3} "
              f"{row.latency_ms:>6}  {row.detail}")


def print_measures(rows: list[Row]) -> None:
    frauds = [r for r in rows if r.expected != Risk.NONE]
    legit = [r for r in rows if r.expected == Risk.NONE]
    caught = sum(r.got != Risk.NONE for r in frauds)
    false_alarms = sum(r.got != Risk.NONE for r in legit)
    exact = sum(r.ok for r in rows)
    mean_ms = sum(r.latency_ms for r in rows) / len(rows) if rows else 0.0
    max_ms = max((r.latency_ms for r in rows), default=0)
    print("\nMăsuri (mesaje):")
    print(f"  fraude prinse:     {caught}/{len(frauds)}")
    print(f"  alarme false:      {false_alarms}/{len(legit)}")
    print(f"  risc exact:        {exact}/{len(rows)}")
    print(f"  latență medie:     {mean_ms:.0f} ms (maximă {max_ms} ms; ținta < 5000 ms)")


async def main_async(include_calls: bool, subject: str) -> int:
    mode = "model + rezervă" if settings.llm_enabled else "doar regulile de rezervă (LLM_ENABLED=false)"
    print(f"Mod: {mode}; model: {settings.anthropic_model}")
    rows = await run_messages(subject)
    print_table("Mesaje (F2)", rows)
    print_measures(rows)
    call_rows: list[Row] = []
    if include_calls:
        call_rows = [await run_call(name, risk) for name, risk in CALL_EXPECTED.items()]
        print_table("Apeluri (F1, simulate replică cu replică; detalii = prima avertizare)", call_rows)
    failed = [r.name for r in [*rows, *call_rows] if not r.ok]
    print(f"\nRezultat: {'toate scenariile trec' if not failed else 'eșuează: ' + ', '.join(failed)}")
    return 1 if failed else 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Rulează scenariile de demo Vatra.")
    parser.add_argument("--no-calls", action="store_true", help="sare peste scenariile de apel")
    parser.add_argument("--subject", default="mem_eval", help="subject_id folosit la verificări")
    parser.add_argument("--verbose", action="store_true", help="arată logurile agenților")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO if args.verbose else logging.WARNING,
                        format="%(levelname)s %(name)s %(message)s")
    return asyncio.run(main_async(not args.no_calls, args.subject))


if __name__ == "__main__":
    raise SystemExit(main())
