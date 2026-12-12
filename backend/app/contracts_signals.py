"""Contractele semnalelor din coloana „Țintă”: PROPOSAL („aș vrea să vorbim”) și ALL_GOOD
(rezumatul săptămânal, doar numere). Enumerările noi (`SignalType.PROPOSAL`, `SignalType.ALL_GOOD`,
`ProposalKind`) și `SIGNAL_FIELDS` stau în `contracts.py`; aici sunt limitele și modelele noi.

Oglinda Android: `core/model/ConnectionContracts.kt`.
"""

from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import Field

from app.contracts import (
    REQUEST_ID_PATTERN,
    DeliveryStatus,
    Model,
    ProposalKind,
    SignalType,
)

# Limitele numerelor din ALL_GOOD (poarta le verifică din nou, ca orice câmp al semnalului).
ALL_GOOD_PERIOD_MIN = 1
ALL_GOOD_PERIOD_MAX = 31
ALL_GOOD_COUNT_MAX = 10_000


# --------------------------------------------------- semnalele (zona familiei)


class ProposalSignal(Model):
    """Destinatarul nu e câmp al semnalului: îl dă apelantul porții (`submit(..., to=...)`)."""

    signal_id: str
    type: Literal[SignalType.PROPOSAL]
    subject_id: str
    kind: ProposalKind
    created_at: datetime


class AllGoodSignal(Model):
    signal_id: str
    type: Literal[SignalType.ALL_GOOD]
    subject_id: str
    period_days: int = Field(ge=ALL_GOOD_PERIOD_MIN, le=ALL_GOOD_PERIOD_MAX)
    messages_checked: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)
    warnings: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)
    help_requests: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)
    created_at: datetime


# ------------------------------------------------------------------- API


class AllGoodRequest(Model):
    """`POST /companion/all-good`: contoarele de pe telefon pentru perioada încheiată. Doar numere."""

    request_id: str = Field(pattern=REQUEST_ID_PATTERN)
    period_days: int = Field(ge=ALL_GOOD_PERIOD_MIN, le=ALL_GOOD_PERIOD_MAX)
    messages_checked: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)
    warnings: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)
    help_requests: int = Field(ge=0, le=ALL_GOOD_COUNT_MAX)


class AllGoodResponse(Model):
    """Câte semnale au trecut de poartă și câte au fost respinse (respingerile sunt în jurnal)."""

    sent: int
    rejected: int


class SignalCardOut(Model):
    """`GET /signals/{signal_id}`: un card PROPOSAL sau ALL_GOOD, recitit cu verificarea accesului."""

    signal_id: str
    kind: SignalType
    subject_id: str
    subject_name: str
    proposal_kind: ProposalKind | None = None
    period_days: int | None = None
    messages_checked: int | None = None
    warnings: int | None = None
    help_requests: int | None = None
    delivery_status: DeliveryStatus | None = None
    created_at: datetime


class TalkedResponse(Model):
    """`POST /signals/{signal_id}/talked` („Am vorbit”): livrarea confirmată, contactul înregistrat."""

    delivery_status: DeliveryStatus
