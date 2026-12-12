"""Rezultatul porții, așa cum îl primesc apelanții (rutele, WebSocket-ul apelului, scutul)."""

from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum

from app.contracts import GateDecision


class Reason(StrEnum):
    """Motivele de respingere (WP-A2), plus BAD_VALUE și DUPLICATE_SIGNAL."""

    NO_CONSENT = "NO_CONSENT"
    EXPIRED = "EXPIRED"
    REVOKED = "REVOKED"
    EXTRA_FIELD = "EXTRA_FIELD"
    MISSING_FIELD = "MISSING_FIELD"
    BAD_SITUATION = "BAD_SITUATION"
    NOT_AUTO_SEND = "NOT_AUTO_SEND"
    UNKNOWN_TYPE = "UNKNOWN_TYPE"
    NO_RECIPIENT = "NO_RECIPIENT"
    BAD_VALUE = "BAD_VALUE"                 # un câmp are tipul sau forma greșită
    DUPLICATE_SIGNAL = "DUPLICATE_SIGNAL"   # signal_id folosit deja de alt titular
    # coloana „Țintă” (PROPOSAL, ALL_GOOD)
    MANUAL_ONLY = "MANUAL_ONLY"             # PROPOSAL pornit automat: pleacă doar apăsat de om
    NOT_LINKED = "NOT_LINKED"               # PROPOSAL către cineva fără legătură activă cu titularul
    MINOR_SUBJECT = "MINOR_SUBJECT"         # ALL_GOOD despre un minor (principiul 6)


@dataclass(frozen=True)
class GateResult:
    decision: GateDecision
    reason: str | None
    signal_id: str
    incident_id: str | None = None
    recipients: tuple[str, ...] = ()
    recipient_names: tuple[str, ...] = ()

    @property
    def allowed(self) -> bool:
        return self.decision is GateDecision.ALLOW
