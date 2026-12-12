"""Escaladarea unui HELP_REQUEST nepreluat (F1 pas 7, punctul 8 din lista de verificare).

Cererea trece la următorul om de sprijin doar dacă poarta o permite pentru el: același
semnal, cu consimțământul lui (regula 1), evaluat de aceeași funcție pură. Escaladarea nu e
un semnal pornit automat nou (cererea a fost deja permisă), deci se evaluează cu auto=False.
Un singur nivel. Decizia intră în jurnalul titularului (regula 8). Apelantul (worker-ul) face commit.
"""

from __future__ import annotations

import logging
from datetime import datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts import GateDecision, IncidentState, SignalType
from app.db import Incident, Signal, utcnow
from app.family.coordinator import choose_helper
from app.family.deliveries import add_deliveries, all_recipients
from app.family.helpers import names_in_order
from app.family.journal import add_entries
from app.family.records import request_id_of
from app.gate.context import GateContext, GrantInfo, load_context
from app.gate.evaluate import Evaluation, evaluate
from app.gate.result import GateResult

log = logging.getLogger("vatra.gate")


def escalate(db: Session, incident_id: str, now: datetime | None = None) -> GateResult | None:
    """Trimite cererea următorului om de sprijin permis; None dacă nu mai e nimic de făcut."""
    now = now or utcnow()
    incident = db.scalar(select(Incident).where(Incident.id == incident_id).with_for_update())
    if incident is None or incident.state != IncidentState.HELP_REQUESTED.value:
        log.info("gate.escalate_skipped incident_id=%s state=%s", incident_id, incident.state if incident else "-")
        return None
    signal = db.get(Signal, incident.signal_id)
    if signal is None or signal.type != SignalType.HELP_REQUEST.value:
        return None

    ctx = load_context(db, signal.subject_id)
    allowed = _allowed_candidates(signal, ctx, all_recipients(db, signal.signal_id), now)
    if not allowed:
        log.info("gate.escalate_no_candidate incident_id=%s", incident_id)
        return None

    helper_id = choose_helper(tuple(allowed))
    evaluation = allowed[helper_id]
    add_deliveries(
        db,
        signal_id=signal.signal_id,
        signal_type=signal.type,
        request_id=request_id_of(signal.signal_id),
        recipients=(helper_id,),
        now=now,
        push=True,
    )
    incident.assigned_helper_id = helper_id
    add_entries(
        db,
        owner_id=signal.subject_id,
        signal_id=signal.signal_id,
        signal_type=SignalType.HELP_REQUEST,
        recipients=(helper_id,),
        fields=evaluation.fields,
        grant_version=evaluation.grant_version,
        decision=GateDecision.ALLOW,
        reason=None,
        now=now,
    )
    log.info("gate.escalated incident_id=%s helper_id=%s", incident_id, helper_id)
    return GateResult(
        decision=GateDecision.ALLOW,
        reason=None,
        signal_id=signal.signal_id,
        incident_id=incident.id,
        recipients=(helper_id,),
        recipient_names=names_in_order(db, (helper_id,)),
    )


def _allowed_candidates(
    signal: Signal, ctx: GateContext, already: frozenset[str], now: datetime
) -> dict[str, Evaluation]:
    """Oamenii de sprijin rămași, în ordinea priorității, pentru care poarta spune ALLOW."""
    allowed: dict[str, Evaluation] = {}
    for helper_id in ctx.helpers:
        if helper_id in already:
            continue
        grant = next(
            (g for g in ctx.grants_for(helper_id, SignalType.HELP_REQUEST.value) if g.active_at(now)), None
        )
        if grant is None:
            continue
        evaluation = evaluate(_signal_for(signal, grant), ctx, now, auto=False)
        if evaluation.decision is GateDecision.ALLOW:
            allowed[helper_id] = evaluation
    return allowed


def _signal_for(signal: Signal, grant: GrantInfo) -> dict[str, Any]:
    return {
        "signal_id": signal.signal_id,
        "type": signal.type,
        "subject_id": signal.subject_id,
        "situation": signal.situation,
        "urgency": signal.urgency,
        "grant_id": grant.id,
        "grant_version": grant.version,
        "created_at": signal.created_at,
    }
