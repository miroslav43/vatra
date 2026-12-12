"""Poarta de consimțământ: singurul drum dintre zona privată și zona familiei.

Cod determinist, fără model (ARCHITECTURE, „Poarta de consimțământ”, regulile 1–10):

- `evaluate.py`: funcția pură `evaluate(signal, ctx, now, *, auto=False) -> Evaluation`;
- `context.py`: `load_context(db, subject_id) -> GateContext` (consimțăminte, legături, roluri);
- `submit.py`: `submit(db, signal, *, auto=False) -> GateResult` (jurnal, incident sau livrări);
- `help.py`: `help_now(...)`, `request_help(...)` (semnalele de ajutor construite pe server);
- `escalate.py`: `escalate(db, incident_id)` (worker-ul, la un HELP_REQUEST nepreluat);
- `connection.py`: `propose_call(...)`, `send_all_good(...)` (PROPOSAL și ALL_GOOD, coloana „Țintă”).

Apelantul face commit.
"""

from __future__ import annotations

from app.gate.connection import AllGoodCounts, AllGoodOutcome, propose_call, send_all_good
from app.gate.context import GateContext, load_context
from app.gate.escalate import escalate
from app.gate.evaluate import Evaluation, evaluate
from app.gate.help import help_now, request_help
from app.gate.result import GateResult, Reason
from app.gate.submit import submit

__all__ = [
    "AllGoodCounts",
    "AllGoodOutcome",
    "Evaluation",
    "GateContext",
    "GateResult",
    "Reason",
    "escalate",
    "evaluate",
    "help_now",
    "load_context",
    "propose_call",
    "request_help",
    "send_all_good",
    "submit",
]
