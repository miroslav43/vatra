"""`gate.submit()`: evaluează, scrie jurnalul și, la ALLOW, deschide incidentul sau livrările.

Singurul drum dintre zona privată și zona familiei. Apelantul face commit (și la REJECT,
ca respingerea să rămână în jurnal). Logurile: identificatori, decizie, motiv, durată.
"""

from __future__ import annotations

import logging
import time
from collections.abc import Mapping
from datetime import datetime
from typing import Any

from sqlalchemy.orm import Session

from app.contracts import GateDecision
from app.db import Signal, utcnow
from app.family.connection_signals import record_connection_signal
from app.family.deliveries import record_status_signal
from app.family.helpers import names_in_order
from app.family.incidents import existing_outcome, open_incident
from app.family.journal import add_entries
from app.family.records import DeliveredSignal, request_id_of
from app.gate.context import load_context
from app.gate.evaluate import Evaluation, evaluate, safe_id
from app.gate.result import GateResult, Reason

log = logging.getLogger("vatra.gate")


def submit(
    db: Session, signal: Mapping[str, Any], *, auto: bool = False, to: str | None = None
) -> GateResult:
    """Trece semnalul prin poartă. `auto=True`: pornit fără apăsarea omului (ex. apelul la risc mare).

    `to`: destinatarul, doar pentru PROPOSAL și ALL_GOOD (nu e câmp al semnalului; poarta verifică
    legătura, respectiv acordul). Celelalte tipuri își iau destinatarii din reguli.
    """
    started = time.monotonic()
    if not isinstance(signal, Mapping):
        _log("", None, None, auto, GateDecision.REJECT, Reason.BAD_VALUE.value, 0, started)
        return GateResult(decision=GateDecision.REJECT, reason=Reason.BAD_VALUE.value, signal_id="")

    signal_id = safe_id(signal.get("signal_id"))
    raw_subject = signal.get("subject_id")
    subject_id = raw_subject if isinstance(raw_subject, str) else None

    replay = _replay(db, signal_id, subject_id)
    if replay is not None:
        _log(signal_id, None, subject_id, auto, replay.decision, replay.reason, len(replay.recipients), started, True)
        return replay

    now = utcnow()
    evaluation = evaluate(signal, load_context(db, subject_id), now, auto=auto, to=to)
    if evaluation.decision is GateDecision.REJECT:
        _journal(db, evaluation, evaluation.recipients, now)
        _log_evaluation(evaluation, auto, 0, started)
        return GateResult(
            decision=GateDecision.REJECT, reason=evaluation.reason, signal_id=evaluation.signal_id
        )

    delivered = _deliver(db, evaluation, now)
    if delivered.created:
        _journal(db, evaluation, delivered.recipients, now)
    _log_evaluation(evaluation, auto, len(delivered.recipients), started, not delivered.created)
    return GateResult(
        decision=GateDecision.ALLOW,
        reason=None,
        signal_id=delivered.signal_id,
        incident_id=delivered.incident_id,
        recipients=delivered.recipients,
        recipient_names=names_in_order(db, delivered.recipients),
    )


def _replay(db: Session, signal_id: str, subject_id: str | None) -> GateResult | None:
    """Aceeași cerere retrimisă: același rezultat, fără o nouă evaluare și fără jurnal dublu."""
    if not signal_id:
        return None
    existing = db.get(Signal, signal_id)
    if existing is None:
        return None
    if existing.subject_id != subject_id:
        return GateResult(
            decision=GateDecision.REJECT, reason=Reason.DUPLICATE_SIGNAL.value, signal_id=signal_id
        )
    outcome = existing_outcome(db, signal_id, existing.subject_id)
    return GateResult(
        decision=GateDecision.ALLOW,
        reason=None,
        signal_id=signal_id,
        incident_id=outcome.incident_id,
        recipients=outcome.recipients,
        recipient_names=names_in_order(db, outcome.recipients),
    )


def _deliver(db: Session, evaluation: Evaluation, now: datetime) -> DeliveredSignal:
    record = evaluation.record
    if record is None:
        raise ValueError("un semnal permis are mereu forma curată")
    if record.is_help:
        return open_incident(
            db,
            record,
            recipients=evaluation.recipients,
            request_id=request_id_of(record.signal_id),
            now=now,
        )
    if record.details_row() is not None:
        return record_connection_signal(db, record, evaluation.recipients, now)  # PROPOSAL, ALL_GOOD
    return record_status_signal(db, record, evaluation.recipients, now)


def _journal(db: Session, evaluation: Evaluation, recipients: tuple[str, ...], now: datetime) -> None:
    """Regula 8: o intrare pe destinatar la ALLOW, o intrare la REJECT. Fără titular cunoscut, doar log."""
    if evaluation.subject_id is None or evaluation.signal_type is None:
        log.info("gate.journal_skipped signal_id=%s reason=%s", evaluation.signal_id, evaluation.reason)
        return
    add_entries(
        db,
        owner_id=evaluation.subject_id,
        signal_id=evaluation.signal_id or None,
        signal_type=evaluation.signal_type,
        recipients=recipients or (None,),
        fields=evaluation.fields,
        grant_version=evaluation.grant_version,
        decision=evaluation.decision,
        reason=evaluation.reason,
        now=now,
    )


def _log_evaluation(
    evaluation: Evaluation, auto: bool, recipients: int, started: float, replay: bool = False
) -> None:
    _log(
        evaluation.signal_id,
        evaluation.signal_type.value if evaluation.signal_type else None,
        evaluation.subject_id,
        auto,
        evaluation.decision,
        evaluation.reason,
        recipients,
        started,
        replay,
    )


def _log(
    signal_id: str,
    signal_type: str | None,
    subject_id: str | None,
    auto: bool,
    decision: GateDecision,
    reason: str | None,
    recipients: int,
    started: float,
    replay: bool = False,
) -> None:
    log.info(
        "gate.decision signal_id=%s type=%s subject_id=%s auto=%s decision=%s reason=%s "
        "recipients=%d replay=%s ms=%d",
        signal_id or "-",
        signal_type or "-",
        safe_id(subject_id) or "-",
        auto,
        decision.value,
        reason or "-",
        recipients,
        replay,
        (time.monotonic() - started) * 1000,
    )
