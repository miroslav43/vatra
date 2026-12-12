"""Poarta de consimțământ: singurul drum dintre zona privată și zona familiei.

Deocamdată stub: orice semnal este respins cu NOT_IMPLEMENTED.
WP-A1 scrie versiunea minimă (gate/submit.py), WP-A2 regulile complete (gate/evaluate.py).
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any

from sqlalchemy.orm import Session

from app.contracts import GateDecision

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class GateResult:
    decision: GateDecision
    reason: str | None
    signal_id: str
    incident_id: str | None = None
    recipients: tuple[str, ...] = ()


def submit(db: Session, signal: dict[str, Any], *, auto: bool = False) -> GateResult:
    """Evaluează semnalul, scrie jurnalul și, la ALLOW, deschide incidentul sau livrările."""
    raw_id = signal.get("signal_id")
    signal_id = raw_id if isinstance(raw_id, str) else ""
    log.info("gate.submit stub signal_id=%s auto=%s decision=REJECT", signal_id, auto)
    return GateResult(decision=GateDecision.REJECT, reason="NOT_IMPLEMENTED", signal_id=signal_id)
