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

Corecția omului („Îl cunosc, nu e fraudă”, cadrul `correction`): constatările de până acum se
șterg din memorie, iar dovezile din replicile primite înainte de corecție nu mai pot reapărea
(`corrections.py`, după numărul de ordine al replicilor, nu după text); nivelul trimis și dovezile
externe se resetează, ca o replică nouă (chiar cu aceeași frază) să poată avertiza din nou. O
cerere de ajutor deja trimisă rămâne (omul o închide din aplicație).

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
from app.companions.call_logic import (
    identity_claim_only,
    context_risk,
    merge_by_pattern,
    merge_reports,
    situation_for,
    strong_patterns,
)
from app.companions.calls import WINDOW, analyze_call, window_text
from app.companions.corrections import after_correction, drop_predating, numbered, quoted_hits, rule_hits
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

# Reexportate pentru importurile vechi (eval/run_scenarios.py, documentația WP-B2).
__all__ = ["CallSession", "CallState", "context_risk", "merge_by_pattern", "merge_reports",
           "situation_for", "strong_patterns"]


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
    corrections: int = 0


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
        self._rules_from = 0  # numărul primei replici care n-a trecut încă prin reguli
        self._context_at: float | None = None
        self._worker: asyncio.Task[None] | None = None
        self._closed = False
        self._corrected_before = 0  # replicile cu număr mai mic au fost corectate de om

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
        seq = self._state.segments  # contor monoton al sesiunii; nu depinde de memorie
        memory.append_segment(self.key, speaker if speaker in _SPEAKERS else "unknown", clean, seq=seq)
        self._state = replace(self._state, segments=seq + 1)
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

    async def on_correction(self) -> int:
        """„Îl cunosc, nu e fraudă”: anulează constatările de până acum; întoarce câte s-au șters."""
        if self._closed:
            return 0
        removed = memory.clear_findings(self.key)
        self._corrected_before = self._state.segments  # toate replicile primite până acum
        self._state = replace(
            self._state, sent_risk=Risk.NONE, report=EMPTY_REPORT,
            corrections=self._state.corrections + 1,
        )
        logger.info("call.correction call=%s findings_removed=%d", self.session_id, len(removed))
        return len(removed)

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
        all_segments = numbered(entry.seqs, entry.segments) if entry else []
        if not all_segments:
            return
        corrections = self._state.corrections
        window = all_segments[-WINDOW:]
        segments = [segment for _, segment in window]
        analyzed = window_text(segments)
        # Prag minim: regulile deterministe trec peste FIECARE segment sosit de la ultima analiză
        # (cu puțin context), nu doar peste fereastra modelului: o rafală de replici nu le ocolește.
        # Pozițiile sunt numere de ordine (nu indici în memorie), deci nu derivă dacă memoria expiră.
        first_new = next((i for i, (seq, _) in enumerate(all_segments) if seq >= self._rules_from),
                         len(all_segments))
        span = all_segments[max(0, first_new - WINDOW + 1):]
        self._rules_from = all_segments[-1][0] + 1
        span_text = "\n".join(text for _, (_, text) in span)  # tot șirul, nu doar fereastra de 6
        span_hits = quoted_hits(rule_hits(span), span_text)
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
        # întâi dovezile (citat exact; nimic din replicile corectate), apoi unirea pe tipar;
        # pragul corecției se citește după așteptări: o corecție venită între timp contează
        marker = self._corrected_before
        model = filter_findings([*found, *findings_from_report(report, analyzed, None)], analyzed)
        window_findings = merge_by_pattern([
            *after_correction(quoted_hits(rule_hits(window), analyzed), marker),
            *after_correction(span_hits, marker),
            *drop_predating(model, window, marker),
        ])
        self._remember(window_findings)
        corrected_meanwhile = self._state.corrections != corrections
        self._state = replace(
            self._state,
            # dovezile externe ale unei ferestre de dinainte de corecție nu se mai adună
            report=self._state.report if corrected_meanwhile else merge_reports(self._state.report, report),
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
        received = [f.pattern for f in thresholds.counted(findings)]  # și cele sub prag: o cerere slabă contează
        if identity_claim_only(received, state.banking_open, external):
            return  # doar „sun de la bancă”, fără nicio cerere, nici măcar sub prag
        ceiling = Risk.HIGH if external else base
        if thresholds.risk_rank(ceiling) <= thresholds.risk_rank(state.sent_risk):
            return  # nimic nou de spus: o singură avertizare pe nivel
        judgement, speculative = await asyncio.gather(
            judge(findings, state.report,
                  timeout_s=budget.cap(thresholds.TIMEOUT_JUDGE, _RESERVE_AFTER_JUDGE)),
            explainer.explain(base, patterns, "elder",
                              timeout_s=budget.cap(thresholds.TIMEOUT_EXPLAINER, _RESERVE_AFTER_JUDGE)),
        )
        if self._state.corrections != state.corrections:
            return  # omul a corectat cât lucrau Judecătorul și Explicatorul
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
