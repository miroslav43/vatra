"""Semnalele de ajutor construite pe server: „Ajutor acum” și „Cere ajutor”.

`request_help` o folosesc ruta `POST /companion/help` (auto=False) și WebSocket-ul apelului
la risc mare (auto=True, banda B). Ambele trec prin `submit()`, deci prin aceleași reguli.
Idempotente pe `request_id`: signal_id = "sig_" + request_id.

HELP_REQUEST: candidații sunt oamenii de sprijin pentru care poarta ar spune ALLOW (fiecare cu
consimțământul lui); dacă sunt mai mulți, Vatra Coordonator alege unul (`family.coordinator`),
iar semnalul pleacă cu consimțământul celui ales. Candidații îi primește în ordinea disponibilității
(întâi cei care nu sunt acum în orele lor de liniște, apoi ceilalți, fiecare grup după prioritate),
deci regula de rezervă e primul din această ordine. HELP_NOW nu trece prin coordonator: merge la
toți, imediat, indiferent de program și fără model (principiul 4).
"""

from __future__ import annotations

import re
from datetime import datetime
from typing import Any

from sqlalchemy.orm import Session

from app.contracts import GateDecision, Situation, SignalType, Urgency
from app.db import Signal, utcnow
from app.family.availability_store import order_by_availability
from app.family.coordinator import SignalBrief, coordinate
from app.family.records import signal_id_for
from app.gate.candidates import allowed_candidates, confirm_choice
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
    """HELP_REQUEST către omul de sprijin ales de Vatra Coordonator dintre cei permiși.

    Cu `auto=True` trece doar dacă titularul are `auto_send` pe consimțământul ales (regula 6).
    Dacă regula veche (primul om de sprijin cu consimțământ valid) ar fi respinsă, semnalul pleacă
    tot cu acel consimțământ, ca poarta să spună de ce (NOT_AUTO_SEND, REVOKED…), fără coordonator.
    Al doilea apel cu același `request_id` întoarce același incident, fără să cheme modelul.
    """
    if not _REQUEST_ID.fullmatch(request_id):
        return GateResult(decision=GateDecision.REJECT, reason=Reason.BAD_VALUE.value, signal_id="")
    now = utcnow()
    ctx = load_context(db, subject_id)
    signal_id = signal_id_for(request_id)
    situation_value = situation.value if isinstance(situation, Situation) else situation

    def signal_for(grant: GrantInfo | None) -> dict[str, Any]:
        return {
            "signal_id": signal_id,
            "type": SignalType.HELP_REQUEST.value,
            "subject_id": subject_id,
            "situation": situation_value,
            "urgency": Urgency.HIGH.value,
            "grant_id": grant.id if grant else NO_GRANT_ID,
            "grant_version": grant.version if grant else 0,
            "created_at": now.isoformat(),
        }

    grant = _grant_for_request(ctx, now)
    if grant is not None and db.get(Signal, signal_id) is None:  # retrimiterea merge direct la replay
        allowed = allowed_candidates(ctx, signal_for, now, auto=auto)
        if grant.recipient_id in allowed:
            brief = SignalBrief(SignalType.HELP_REQUEST.value, situation_value, Urgency.HIGH.value)
            # întâi cei disponibili acum, apoi cei în ore de liniște (fiecare grup după prioritate)
            ordered = order_by_availability(db, tuple(allowed), now)
            chosen = coordinate(db, subject_id, brief, ordered, now=now)
            # modelul poate dura: blocăm și reverificăm consimțământul celui ales înainte de submit
            confirmed = confirm_choice(db, subject_id, chosen, signal_for, auto=auto)
            grant = confirmed.candidate.grant if confirmed else _grant_for_request(
                load_context(db, subject_id), utcnow()
            )
    return submit(db, signal_for(grant), auto=auto)


def _grant_for_request(ctx: GateContext, now: datetime) -> GrantInfo | None:
    """Regula: consimțământul valid al primului om de sprijin, după prioritate.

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
