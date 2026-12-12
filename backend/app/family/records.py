"""Forma curată a unui semnal care a trecut de poartă, în tipurile coloanelor din `signals`.

Poarta o construiește după evaluare; zona familiei o primește și o scrie. Nu conține
nimic în afara câmpurilor din `SIGNAL_FIELDS` (00-MASTER §3).
"""

from __future__ import annotations

from dataclasses import asdict, dataclass
from datetime import datetime
from typing import Any

from app.contracts import SignalType

SIGNAL_ID_PREFIX = "sig_"


@dataclass(frozen=True)
class SignalRecord:
    signal_id: str
    type: str
    subject_id: str
    created_at: datetime
    situation: str | None = None
    urgency: str | None = None
    grant_id: str | None = None
    grant_version: int | None = None
    active: bool | None = None

    def as_row(self) -> dict[str, Any]:
        return asdict(self)

    @property
    def is_help(self) -> bool:
        return self.type in (SignalType.HELP_REQUEST.value, SignalType.HELP_NOW.value)


@dataclass(frozen=True)
class DeliveredSignal:
    """Ce s-a întâmplat cu un semnal permis: incidentul (dacă e cazul) și destinatarii lui."""

    signal_id: str
    created: bool
    recipients: tuple[str, ...]
    incident_id: str | None = None


def signal_id_for(request_id: str) -> str:
    """Idempotența (00-MASTER §1, precizarea 4): signal_id = "sig_" + request_id."""
    return SIGNAL_ID_PREFIX + request_id


def request_id_of(signal_id: str) -> str:
    """Inversul lui `signal_id_for`; semnalele fără prefix (ex. scutul) își folosesc id-ul ca atare."""
    return signal_id.removeprefix(SIGNAL_ID_PREFIX) if signal_id.startswith(SIGNAL_ID_PREFIX) else signal_id
