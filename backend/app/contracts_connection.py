"""Contractele agentului Legătură: sugestia „N-ați mai vorbit de ceva vreme” (coloana „Țintă”).

Sugestia o vede DOAR omul însuși (principiul 5): nicio rută nu o arată altcuiva din familie.
Textul de pe ecran e un șablon fix din aplicație, cu numele ales; serverul nu trimite text.

Oglinda Android: `core/model/ConnectionContracts.kt`.
"""

from __future__ import annotations

from datetime import datetime
from enum import StrEnum

from app.contracts import GateDecision, Model, Role


class SuggestionState(StrEnum):
    OPEN = "OPEN"
    DONE = "DONE"            # „Am sunat” sau „Anunță-l că vrei să vorbiți”
    DISMISSED = "DISMISSED"  # „Sar peste”: nicio urmare; doar nu mai întreabă ISOLATION_DAYS zile


class SuggestionOut(Model):
    suggestion_id: str
    candidate_id: str
    candidate_name: str
    candidate_role: Role
    created_at: datetime


class SuggestionResponse(Model):
    """`GET /me/suggestion`: cel mult o sugestie; `null` când nu e cazul."""

    suggestion: SuggestionOut | None = None


class SuggestionActionResponse(Model):
    """`done` / `notify` / `dismiss`. La `notify`, și decizia porții pentru PROPOSAL."""

    state: SuggestionState
    decision: GateDecision | None = None
