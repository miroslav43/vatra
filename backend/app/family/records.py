"""Forma curată a unui semnal care a trecut de poartă, în tipurile coloanelor din `signals`.

Poarta o construiește după evaluare; zona familiei o primește și o scrie. Nu conține
nimic în afara câmpurilor din `SIGNAL_FIELDS` (00-MASTER §3).
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from typing import Any

from app.contracts import SignalType

SIGNAL_ID_PREFIX = "sig_"
# Coloanele tabelului `signals`. Restul câmpurilor semnalelor noi (PROPOSAL, ALL_GOOD) stau în
# `signal_details` (create_all nu adaugă coloane la un tabel existent).
SIGNAL_COLUMNS: tuple[str, ...] = (
    "signal_id", "type", "subject_id", "created_at", "situation", "urgency",
    "grant_id", "grant_version", "active",
)
DETAIL_COLUMNS: tuple[str, ...] = ("kind", "period_days", "messages_checked", "warnings", "help_requests")
_WITH_DETAILS: frozenset[str] = frozenset({SignalType.PROPOSAL.value, SignalType.ALL_GOOD.value})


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
    kind: str | None = None                 # PROPOSAL: valoarea din ProposalKind
    period_days: int | None = None          # ALL_GOOD: doar numere
    messages_checked: int | None = None
    warnings: int | None = None
    help_requests: int | None = None

    def as_row(self) -> dict[str, Any]:
        """Rândul din `signals` (fără câmpurile din `signal_details`)."""
        return {name: getattr(self, name) for name in SIGNAL_COLUMNS}

    def details_row(self) -> dict[str, Any] | None:
        """Rândul din `signal_details`, doar pentru PROPOSAL și ALL_GOOD."""
        if self.type not in _WITH_DETAILS:
            return None
        return {"signal_id": self.signal_id, **{name: getattr(self, name) for name in DETAIL_COLUMNS}}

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
