"""Semnalele de ajutor construite pe server: „Ajutor acum” și „Cere ajutor”.

`request_help` o folosesc ruta `POST /companion/help` (auto=False) și WebSocket-ul apelului
la risc mare (auto=True, banda B). Ambele trec prin `submit()`, deci prin aceleași reguli.
Idempotente pe `request_id`: signal_id = "sig_" + request_id.
"""

from __future__ import annotations

import re
from datetime import datetime

from sqlalchemy.orm import Session

from app.contracts import GateDecision, Situation, SignalType, Urgency
from app.db import utcnow
from app.family.records import signal_id_for
from app.gate.context import GateContext, GrantInfo, load_context
from app.gate.result import GateResult, Reason
from app.gate.submit import submit

# signal_id are cel mult 80 de caractere, iar prefixul "sig_" ocupă 4.
_REQUEST_ID = re.compile(r"[A-Za-z0-9_-]{1,76}")
# Fără niciun consimțământ: un id care nu există, ca poarta să respingă cu NO_CONSENT (și să scrie jurnalul).
NO_GRANT_ID = "grt_none"


def help_now(db: Session, subject_id: str, *, request_id: str) -> GateResult:
    """HELP_NOW: către toți oamenii de sprijin activi, fără consimțământ (regula 4). Apăsat de om."""
    if not _REQUEST_ID.fullmatch(request_id):
        return GateResult(decision=GateDecision.REJECT, reason=Reason.BAD_VALUE.value, signal_id="")
    signal = {
        "signal_id": signal_id_for(request_id),
        "type": SignalType.HELP_NOW.value,
        "subject_id": subject_id,
        "urgency": Urgency.HIGH.value,
        "created_at": utcnow().isoformat(),
    }
    return submit(db, signal, auto=False)


def request_help(
    db: Session, subject_id: str, situation: Situation, *, auto: bool, request_id: str
) -> GateResult:
    """HELP_REQUEST către primul om de sprijin (după prioritate) cu consimțământ valid.

    Cu `auto=True` trece doar dacă titularul are `auto_send` pe acel consimțământ (regula 6),
    altfel REJECT cu NOT_AUTO_SEND. Al doilea apel cu același `request_id` întoarce același incident.
    """
    if not _REQUEST_ID.fullmatch(request_id):
        return GateResult(decision=GateDecision.REJECT, reason=Reason.BAD_VALUE.value, signal_id="")
    now = utcnow()
    grant = _grant_for_request(load_context(db, subject_id), now)
    signal = {
        "signal_id": signal_id_for(request_id),
        "type": SignalType.HELP_REQUEST.value,
        "subject_id": subject_id,
        "situation": situation.value if isinstance(situation, Situation) else situation,
        "urgency": Urgency.HIGH.value,
        "grant_id": grant.id if grant else NO_GRANT_ID,
        "grant_version": grant.version if grant else 0,
        "created_at": now.isoformat(),
    }
    return submit(db, signal, auto=auto)


def _grant_for_request(ctx: GateContext, now: datetime) -> GrantInfo | None:
    """Consimțământul valid al primului om de sprijin, după prioritate.

    Dacă niciunul nu e valid, consimțământul primului om de sprijin oricum (revocat sau
    expirat), ca poarta să spună de ce (REVOKED / EXPIRED) și să scrie în jurnal.
    """
    per_helper = [ctx.grants_for(helper_id, SignalType.HELP_REQUEST.value) for helper_id in ctx.helpers]
    for grants in per_helper:
        valid = next((grant for grant in grants if grant.active_at(now)), None)
        if valid is not None:
            return valid
    for grants in per_helper:
        if grants:
            return grants[-1]
    return None
