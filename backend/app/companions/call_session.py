"""Lanțul pentru un apel în timp real (F1), câte o sesiune pe apel.

Pentru fiecare segment final: memoria incidentului → Triaj (reguli sau model,
`VATRA_CALL_TRIAGE`) → Apeluri (ultimele 6 replici) ∥ Verificator → filtrul de dovezi →
unirea pe (tipar, direcție) cu regulile ca prag minim → pragurile pe tot apelul →
(Judecător ∥ Explicator) → `warning`, o singură dată pe nivel (doar când riscul urcă).
La risc mare: `gate.request_help(..., auto=True)` → `help_sent` (ALLOW) sau `help_offer`
(REJECT, de exemplu NOT_AUTO_SEND, ori poarta indisponibilă). O singură cerere pe apel.

Regula de context (fără sunet): o aplicație bancară deschisă (`app_foreground`, categoria
`banking`) în timpul unui apel de la un număr necunoscut contează ca un indiciu în plus:
- singură nu pornește nicio avertizare (omul își poate verifica liniștit contul);
- împreună cu un tipar găsit în apel (risc mediu) urcă riscul la mare, ca „două tipare
  diferite în același apel”; Judecătorul nu îl mai poate coborî (2 indicii).

Segmentele care sosesc cât timp lanțul lucrează se analizează împreună, pe fereastra cea
mai nouă (fereastra de 6 replici le cuprinde). Textul stă doar în `memory` (cheia
`call_<session_id>`), se șterge la `close()` și nu apare în loguri: acolo intră doar
identificatori, numere și latențe pe etape.
"""

from __future__ import annotations

import asyncio
import logging
import time
import uuid
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field, replace
from typing import Any

from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from app import gate
from app.companions import explainer, memory, rules, thresholds
from app.companions.calls import WINDOW, analyze_call, window_text
from app.companions.evidence import filter_findings
from app.companions.judge import judge
from app.companions.triage import triage, triage_rules
from app.companions.verifier import (
    EMPTY_REPORT,
    VerifierReport,
    external_evidence,
    findings_from_report,
    verify,
)
from app.contracts import (
    EventType,
    Finding,
    GateDecision,
    Pattern,
    Risk,
    Situation,
    WsHelpOffer,
    WsHelpSent,
    WsWarning,
)
from app.db import session_scope

logger = logging.getLogger("vatra.call")

Send = Callable[[BaseModel], Awaitable[None]]

BANKING_CATEGORY = "banking"
MAX_SEGMENT_CHARS = 1000
_SPEAKERS = frozenset({"other", "elder", "unknown"})
_RESERVE_AFTER_TRIAGE = 3.0  # specialiștii + Judecătorul ∥ Explicatorul
_RESERVE_AFTER_SPECIALISTS = 1.6  # Judecătorul ∥ Explicatorul + marjă
_RESERVE_AFTER_JUDGE = 0.2  # construirea mesajului
_MAX_MATCHES = 3
_LINK_ORDER: dict[str, int] = {"none": 0, "low": 1, "medium": 2, "high": 3}

_BANK_FRAUD = frozenset({
    Pattern.BANK_IMPERSONATION, Pattern.SAFE_ACCOUNT, Pattern.CODE_REQUEST, Pattern.REMOTE_ACCESS,
})
_IMPERSONATION = frozenset({Pattern.RELATIVE_IN_TROUBLE, Pattern.CHANGED_NUMBER})


# ------------------------------------------------------------ funcții pure


def situation_for(patterns: list[Pattern]) -> Situation:
    """Situația din catalog pentru cererea de ajutor, după tiparul cel mai grav."""
    for pattern in rules.ordered(patterns):
        if pattern in _BANK_FRAUD:
            return Situation.POSSIBLE_BANK_FRAUD
        if pattern in _IMPERSONATION:
            return Situation.POSSIBLE_IMPERSONATION
    return Situation.URGENT


def merge_by_pattern(findings: list[Finding]) -> list[Finding]:
    """Regulile sunt prag minim: pentru același (tipar, direcție) rămâne încrederea maximă."""
    best: dict[tuple[Pattern, str], Finding] = {}
    for finding in findings:
        key = (finding.pattern, finding.direction)
        if key not in best or finding.confidence > best[key].confidence:
            best[key] = finding
    return list(best.values())


def strong_patterns(findings: list[Finding]) -> list[Pattern]:
    """Tiparele primite peste WARN_SOFT, în ordinea priorității pentru mesaj."""
    return rules.ordered([
        f.pattern for f in thresholds.counted(findings) if f.confidence >= thresholds.WARN_SOFT
    ])


def context_risk(base: Risk, banking_open: bool) -> Risk:
    """Regula aplicației bancare: un tipar (risc mediu) + aplicația bancară → risc mare."""
    if banking_open and base == Risk.MEDIUM:
        return Risk.HIGH
    return base


def merge_reports(old: VerifierReport, new: VerifierReport) -> VerifierReport:
    """Dovezile externe se adună pe tot apelul (un număr raportat rămâne raportat)."""
    matches = list({m.title: m for m in [*old.matches, *new.matches]}.values())[:_MAX_MATCHES]
    link_risk = max(old.link_risk, new.link_risk, key=_LINK_ORDER.__getitem__)
    return VerifierReport(
        matches=matches, number_known=old.number_known or new.number_known, link_risk=link_risk
    )


@dataclass(frozen=True)
class _Budget:
    deadline: float

    @classmethod
    def from_now(cls) -> _Budget:
        return cls(time.monotonic() + thresholds.CALL_BUDGET_S)

    def cap(self, agent_max: float, reserve: float) -> float:
        return max(0.0, min(agent_max, self.deadline - time.monotonic() - reserve))


@dataclass(frozen=True)
class CallState:
    sent_risk: Risk = Risk.NONE
    help_requested: bool = False
    banking_open: bool = False
    report: VerifierReport = field(default_factory=lambda: EMPTY_REPORT)
    segments: int = 0
    analyses: int = 0
    warnings: int = 0


async def _no_report() -> VerifierReport:
    return EMPTY_REPORT


def _ms(since: float) -> int:
    return int((time.monotonic() - since) * 1000)


def _request_help_sync(subject_id: str, situation: Situation, request_id: str) -> Any:
    """Singurul drum spre familie: poarta, într-o tranzacție proprie (rulează într-un fir)."""
    request_help = getattr(gate, "request_help", None)
    if request_help is None:
        raise RuntimeError("app.gate.request_help nu există încă")
    with session_scope() as db:
        return request_help(db, subject_id, situation, auto=True, request_id=request_id)


# ------------------------------------------------------------- sesiunea


class CallSession:
    """Starea unui apel: memoria, nivelul deja trimis, cererea de ajutor, contextul."""

    def __init__(
        self,
        subject_id: str,
        send: Send,
        *,
        session_id: str | None = None,
        unknown_number: bool = True,
    ) -> None:
        if not subject_id or not subject_id.strip():
            raise ValueError("Lipsește identificatorul omului protejat.")
        self.subject_id = subject_id
        self.session_id = session_id or uuid.uuid4().hex
        self.key = f"call_{self.session_id}"
        self._send = send
        self._unknown_number = unknown_number
        self._state = CallState()
        self._started = time.monotonic()
        self._wake = asyncio.Event()
        self._pending_since: float | None = None  # sosirea celui mai vechi segment neanalizat
        self._rules_upto = 0  # câte segmente au trecut deja prin regulile deterministe
        self._context_at: float | None = None
        self._worker: asyncio.Task[None] | None = None
        self._closed = False

    @property
    def state(self) -> CallState:
        return self._state

    def _ensure_worker(self) -> None:
        if self._worker is None and not self._closed:
            self._worker = asyncio.create_task(self._run(), name=f"call-{self.session_id[:8]}")

    async def on_segment(self, speaker: str, text: str) -> None:
        """Un segment final: intră în memorie, iar lanțul pornește în fundal."""
        clean = text.strip()[:MAX_SEGMENT_CHARS]
        if self._closed or not clean:
            return
        memory.append_segment(self.key, speaker if speaker in _SPEAKERS else "unknown", clean)
        self._state = replace(self._state, segments=self._state.segments + 1)
        if self._pending_since is None:
            self._pending_since = time.monotonic()
        self._ensure_worker()
        self._wake.set()

    async def on_app_foreground(self, category: str) -> None:
        """Semnal de context, fără sunet: aplicația bancară deschisă în timpul apelului."""
        if self._closed or category != BANKING_CATEGORY or self._state.banking_open:
            return
        if not self._unknown_number:
            logger.info("call.context_ignored call=%s reason=known_number", self.session_id)
            return
        self._state = replace(self._state, banking_open=True)
        logger.info("call.context call=%s banking_open=true", self.session_id)
        if self._context_at is None:
            self._context_at = time.monotonic()
        self._ensure_worker()
        self._wake.set()

    async def close(self, reason: str = "call_ended") -> bool:
        """Oprește lanțul și șterge memoria apelului. True dacă exista o intrare în memorie."""
        if self._closed:
            return False
        self._closed = True
        if self._worker is not None and not self._worker.done():
            self._worker.cancel()
            try:
                await self._worker
            except asyncio.CancelledError:
                pass
        removed = memory.clear(self.key)
        state = self._state
        logger.info(
            "call.closed call=%s reason=%s duration_ms=%d segments=%d analyses=%d warnings=%d "
            "max_risk=%s help_requested=%s memory_entry_removed=%s memory_size=%d",
            self.session_id, reason, _ms(self._started), state.segments, state.analyses,
            state.warnings, state.sent_risk.value, state.help_requested, removed, memory.size(),
        )
        return removed

    # ------------------------------------------------------------ lanțul

    async def _run(self) -> None:
        while not self._closed:
            await self._wake.wait()
            self._wake.clear()
            pending_since, self._pending_since = self._pending_since, None
            context_at, self._context_at = self._context_at, None
            try:
                if pending_since is not None:
                    await self._analyze(pending_since)
                elif context_at is not None:
                    await self._decide(context_at, _Budget.from_now())
            except asyncio.CancelledError:
                raise
            except Exception as exc:  # noqa: BLE001 - un segment eșuat nu oprește apelul
                logger.error("call.analysis_failed call=%s error=%s", self.session_id,
                             type(exc).__name__)

    async def _specialists(self, analyzed: str, budget: _Budget) -> tuple[set[str], str]:
        if thresholds.CALL_TRIAGE == "model":
            chosen = await triage(
                EventType.CALL_SEGMENT, analyzed,
                timeout_s=budget.cap(thresholds.TIMEOUT_TRIAGE, _RESERVE_AFTER_TRIAGE),
            )
            return {*chosen, "calls"}, "model"  # agentul Apeluri pornește mereu
        return set(triage_rules(EventType.CALL_SEGMENT, analyzed)), "rules"

    async def _analyze(self, trigger_at: float) -> None:
        started = time.monotonic()
        budget = _Budget.from_now()
        entry = memory.get(self.key)
        all_segments = list(entry.segments) if entry else []
        if not all_segments:
            return
        segments = all_segments[-WINDOW:]
        analyzed = window_text(segments)
        # Prag minim: regulile deterministe trec peste FIECARE segment sosit de la ultima analiză
        # (cu puțin context), nu doar peste fereastra modelului: o rafală de replici nu le ocolește.
        span = all_segments[max(0, self._rules_upto - WINDOW + 1):]
        self._rules_upto = len(all_segments)
        span_text = "\n".join(text for _, text in span)  # tot șirul, nu doar fereastra de 6
        span_hints = filter_findings(rules.detect_segments(span), span_text)
        specialists, triage_mode = await self._specialists(analyzed, budget)
        triage_ms = _ms(started)
        hints = rules.detect_segments(segments)  # prag minim + tipare pentru Verificator
        cap_calls = budget.cap(thresholds.TIMEOUT_CALLS, _RESERVE_AFTER_SPECIALISTS)
        cap_verifier = budget.cap(thresholds.TIMEOUT_VERIFIER, _RESERVE_AFTER_SPECIALISTS)
        found, report = await asyncio.gather(
            analyze_call(segments, timeout_s=cap_calls),
            verify(analyzed, None, hints, timeout_s=cap_verifier)
            if "verifier" in specialists else _no_report(),
        )
        specialists_ms = _ms(started) - triage_ms
        # întâi dovezile (o constatare fără citat exact se aruncă), apoi unirea pe tipar
        window_findings = merge_by_pattern([
            *filter_findings([*found, *hints, *findings_from_report(report, analyzed, None)], analyzed),
            *span_hints,
        ])
        self._remember(window_findings)
        self._state = replace(
            self._state,
            report=merge_reports(self._state.report, report),
            analyses=self._state.analyses + 1,
        )
        decide_started = time.monotonic()
        await self._decide(trigger_at, budget)
        logger.info(
            "call.analysis call=%s seq=%d triage=%s triage_ms=%d specialists_ms=%d decide_ms=%d "
            "total_ms=%d since_segment_ms=%d",
            self.session_id, self._state.analyses, triage_mode, triage_ms, specialists_ms,
            _ms(decide_started), _ms(started), _ms(trigger_at),
        )

    def _remember(self, findings: list[Finding]) -> None:
        entry = memory.get(self.key)
        known = {f.finding_id for f in entry.findings} if entry else set()
        fresh = [
            f.model_copy(update={"source_event_ids": [self.key]})
            for f in findings if f.finding_id not in known
        ]
        if fresh:
            memory.add_findings(self.key, fresh)

    async def _decide(self, trigger_at: float, budget: _Budget) -> None:
        entry = memory.get(self.key)
        findings = merge_by_pattern(list(entry.findings)) if entry else []
        patterns = strong_patterns(findings)
        state = self._state
        base = context_risk(thresholds.risk_from_findings(findings), state.banking_open)
        if base == Risk.NONE or not patterns:
            return
        external = external_evidence(state.report)
        ceiling = Risk.HIGH if external else base
        if thresholds.risk_rank(ceiling) <= thresholds.risk_rank(state.sent_risk):
            return  # nimic nou de spus: o singură avertizare pe nivel
        judgement, speculative = await asyncio.gather(
            judge(findings, state.report,
                  timeout_s=budget.cap(thresholds.TIMEOUT_JUDGE, _RESERVE_AFTER_JUDGE)),
            explainer.explain(base, patterns, "elder",
                              timeout_s=budget.cap(thresholds.TIMEOUT_EXPLAINER, _RESERVE_AFTER_JUDGE)),
        )
        indicators = len(patterns) + (1 if state.banking_open else 0)
        risk = thresholds.combine_risk(
            base, judgement.risk, distinct_patterns=indicators, external_evidence=external
        )
        if thresholds.risk_rank(risk) <= thresholds.risk_rank(self._state.sent_risk):
            return
        explanation = speculative if risk == base else explainer.fixed(risk, patterns, "elder")
        await self._emit(WsWarning(
            risk=risk, headline=explanation.headline, detail=explanation.detail,
            button_label=explanation.button_label,
        ))
        self._state = replace(self._state, sent_risk=risk, warnings=self._state.warnings + 1)
        logger.info(
            "call.warning call=%s risk=%s patterns=%d banking_open=%s latency_ms=%d",
            self.session_id, risk.value, len(patterns), state.banking_open, _ms(trigger_at),
        )
        if risk == Risk.HIGH and not self._state.help_requested:
            self._state = replace(self._state, help_requested=True)
            await self._request_help(patterns, trigger_at)

    async def _request_help(self, patterns: list[Pattern], trigger_at: float) -> None:
        situation = situation_for(patterns)
        started = time.monotonic()
        try:
            result = await run_in_threadpool(
                _request_help_sync, self.subject_id, situation, f"call_{self.session_id}"
            )
        except Exception as exc:  # noqa: BLE001 - poarta indisponibilă: omul poate cere singur
            logger.error("call.help_failed call=%s error=%s gate_ms=%d", self.session_id,
                         type(exc).__name__, _ms(started))
            await self._emit(WsHelpOffer(situation=situation))
            return
        incident_id = getattr(result, "incident_id", None)
        if getattr(result, "decision", None) == GateDecision.ALLOW and incident_id:
            names = tuple(getattr(result, "recipient_names", ()) or ())
            await self._emit(WsHelpSent(incident_id=incident_id, helper_name=names[0] if names else None))
            logger.info("call.help_sent call=%s incident=%s gate_ms=%d latency_ms=%d",
                        self.session_id, incident_id, _ms(started), _ms(trigger_at))
            return
        logger.info("call.help_offer call=%s decision=%s reason=%s gate_ms=%d", self.session_id,
                    getattr(result, "decision", None), getattr(result, "reason", None), _ms(started))
        await self._emit(WsHelpOffer(situation=situation))

    async def _emit(self, message: BaseModel) -> None:
        try:
            await self._send(message)
        except Exception as exc:  # noqa: BLE001 - o conexiune căzută nu oprește lanțul
            logger.warning("call.send_failed call=%s kind=%s error=%s", self.session_id,
                           getattr(message, "type", "?"), type(exc).__name__)
