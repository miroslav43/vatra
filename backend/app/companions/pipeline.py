"""Lanțul pentru un mesaj verificat la cerere (F2), cu bugetul de 5 secunde.

Triaj → (Mesaje ∥ Verificator) → filtrul de dovezi → praguri → (Judecător ∥ Explicator)
→ pragurile finale. Explicatorul rulează speculativ în paralel cu Judecătorul, pe riscul
din praguri; dacă avizul Judecătorului schimbă riscul, se folosește mesajul fix.

Funcția nu scrie nimic pe disc și nu loghează textul: doar check_id, modul triajului și durata.
Rezultatul stă în memoria incidentului (10 minute), cheia fiind check_id.
"""

from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import time
from dataclasses import dataclass

from pydantic import ValidationError

from app.companions import explainer, memory, rules, thresholds
from app.companions.evidence import filter_findings, normalize_spaces
from app.companions.judge import judge
from app.companions.messages import analyze_message
from app.companions.triage import triage, triage_rules
from app.companions.verifier import (
    EMPTY_REPORT,
    VerifierReport,
    external_evidence,
    findings_from_report,
    verify,
)
from app.contracts import CheckRequest, CheckResponse, EventType, Finding, Pattern, Risk

logger = logging.getLogger("vatra.pipeline")

_RESERVE_AFTER_TRIAGE = 3.0  # specialiștii + Judecătorul ∥ Explicatorul
_RESERVE_AFTER_SPECIALISTS = 1.6  # Judecătorul ∥ Explicatorul + marjă
_RESERVE_AFTER_JUDGE = 0.2  # construirea răspunsului


@dataclass(frozen=True)
class _Budget:
    deadline: float

    def cap(self, agent_max: float, reserve: float) -> float:
        """Timpul dat unui agent: cel mult maximul lui, fără să mănânce rezerva etapelor următoare."""
        return max(0.0, min(agent_max, self.deadline - time.monotonic() - reserve))


def make_check_id(subject_id: str, text: str, sender: str | None = None) -> str:
    """Același text (spațiile normalizate), de la același expeditor, verificat de același om,
    dă același check_id. Câmpurile sunt codate fără ambiguitate (listă JSON)."""
    key = json.dumps([subject_id, sender or "", normalize_spaces(text)], ensure_ascii=False)
    digest = hashlib.sha256(key.encode("utf-8")).hexdigest()
    return "chk_" + digest[:24]


def _merge_by_pattern(findings: list[Finding]) -> list[Finding]:
    """Regulile deterministe sunt un prag minim: modelul poate adăuga constatări, dar nu le
    poate șterge pe cele găsite de reguli. Pentru același tipar și aceeași direcție rămâne
    constatarea cu încrederea cea mai mare."""
    best: dict[tuple[Pattern, str], Finding] = {}
    for finding in findings:
        key = (finding.pattern, finding.direction)
        if key not in best or finding.confidence > best[key].confidence:
            best[key] = finding
    return list(best.values())


def _validated(subject_id: str, text: str, sender: str | None) -> tuple[str, str | None]:
    if not subject_id or not subject_id.strip():
        raise ValueError("Lipsește identificatorul omului care cere verificarea.")
    try:
        request = CheckRequest(text=text.strip(), sender=(sender or "").strip() or None)
    except ValidationError as exc:
        raise ValueError(
            "Textul trebuie să aibă între 1 și 5000 de caractere, iar expeditorul cel mult 200."
        ) from exc
    return request.text, request.sender


async def _specialists(text: str, sender: str | None, budget: _Budget) -> tuple[list[str], str]:
    if thresholds.MESSAGE_TRIAGE == "model":
        chosen = await triage(
            EventType.MESSAGE_SHARED, text,
            timeout_s=budget.cap(thresholds.TIMEOUT_TRIAGE, _RESERVE_AFTER_TRIAGE),
        )
        # Omul a cerut verificarea: agentul Mesaje pornește mereu, orice ar zice Triajul.
        return sorted({*chosen, "messages"}), "model"
    return triage_rules(EventType.MESSAGE_SHARED, text, sender), "rules"


async def _no_report() -> VerifierReport:
    return EMPTY_REPORT


def _warning_patterns(findings: list[Finding]) -> list[Pattern]:
    strong = [f.pattern for f in thresholds.counted(findings) if f.confidence >= thresholds.WARN_SOFT]
    return rules.ordered(strong)


def _none_response(check_id: str) -> CheckResponse:
    headline, detail, button = rules.NONE_MESSAGE
    return CheckResponse(
        check_id=check_id, risk=Risk.NONE, patterns=[], headline=headline, detail=detail,
        button_label=button,
    )


async def _decide(
    check_id: str, findings: list[Finding], report: VerifierReport, budget: _Budget
) -> CheckResponse:
    base = thresholds.risk_from_findings(findings)
    patterns = _warning_patterns(findings)
    if base == Risk.NONE or not patterns:
        return _none_response(check_id)
    cap_judge = budget.cap(thresholds.TIMEOUT_JUDGE, _RESERVE_AFTER_JUDGE)
    cap_explain = budget.cap(thresholds.TIMEOUT_EXPLAINER, _RESERVE_AFTER_JUDGE)
    judgement, speculative = await asyncio.gather(
        judge(findings, report, timeout_s=cap_judge),
        explainer.explain(base, patterns, "elder", timeout_s=cap_explain),
    )
    risk = thresholds.combine_risk(
        base, judgement.risk,
        distinct_patterns=len(patterns), external_evidence=external_evidence(report),
    )
    explanation = speculative if risk == base else explainer.fixed(risk, patterns, "elder")
    return CheckResponse(
        check_id=check_id, risk=risk, patterns=patterns, headline=explanation.headline,
        detail=explanation.detail, button_label=explanation.button_label,
    )


async def check_message(subject_id: str, text: str, sender: str | None = None) -> CheckResponse:
    """Verifică un mesaj trimis de om; întoarce riscul și mesajul pentru ecran.

    Ridică ValueError pentru date de intrare invalide și ConfigError dacă LLM_ENABLED=true
    fără ANTHROPIC_API_KEY. Orice altă problemă a modelului duce la regulile de rezervă.
    """
    started = time.monotonic()
    text, sender = _validated(subject_id, text, sender)
    check_id = make_check_id(subject_id, text, sender)
    cached = memory.peek(check_id)
    if cached is not None and isinstance(cached.response, CheckResponse):
        return cached.response

    budget = _Budget(started + thresholds.CHECK_BUDGET_S)
    specialists, triage_mode = await _specialists(text, sender, budget)
    hints = rules.detect(f"{sender}\n{text}" if sender else text)  # tipare pentru Verificator
    cap = budget.cap(thresholds.TIMEOUT_VERIFIER, _RESERVE_AFTER_SPECIALISTS)
    found, report = await asyncio.gather(
        analyze_message(
            text, sender,
            timeout_s=budget.cap(thresholds.TIMEOUT_MESSAGES, _RESERVE_AFTER_SPECIALISTS),
        ),
        verify(text, sender, hints, timeout_s=cap) if "verifier" in specialists else _no_report(),
    )
    analyzed = f"{sender}\n{text}" if sender else text
    findings = [
        f.model_copy(update={"source_event_ids": [check_id]})
        # întâi dovezile (o constatare fără citat exact se aruncă), abia apoi unirea pe tipar
        for f in _merge_by_pattern(
            filter_findings([*found, *hints, *findings_from_report(report, text, sender)], analyzed)
        )
    ]
    response = await _decide(check_id, findings, report, budget)

    memory.add_findings(check_id, findings)
    memory.set_response(check_id, response)
    logger.info(
        "check check_id=%s triage=%s latency_ms=%d",
        check_id, triage_mode, int((time.monotonic() - started) * 1000),
    )
    return response
