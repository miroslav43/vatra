"""Contractul agentului familiei (docs/plans/WP-K1-agent.md): cele două profiluri, limitele și jurnalul.

Oglinda Android: `core/model/KidAgentContracts.kt`, cu rutele în `core/net/KidAgentApi.kt`.
"""

from __future__ import annotations

from datetime import datetime
from enum import StrEnum
from typing import Annotated, Literal

from pydantic import Field, model_validator

from app.contracts import Model
from app.contracts_kids import ItemOut, KidProfileOut, Trait

AGENT_REASON_MAX = 200
MIN_MINUTES_STEP = 15

Level = Annotated[int, Field(ge=1, le=5)]        # 1 = puțin, 5 = mult
AgentMinutes = Annotated[int, Field(ge=5, le=600)]


class Avoid(StrEnum):
    """Ce bifează părintele la „Ce să evite”."""

    VIOLENCE = "VIOLENCE"        # Violență
    HORROR = "HORROR"            # Groază
    SWEARING = "SWEARING"        # Limbaj urât
    PRANKS = "PRANKS"            # Farse și provocări periculoase
    SPENDING = "SPENDING"        # Reclame și cumpărături în joc
    ROMANCE = "ROMANCE"          # Relații și conținut romantic
    CONSPIRACY = "CONSPIRACY"    # Teorii ale conspirației
    STRANGERS = "STRANGERS"      # Discuții cu necunoscuți


class ParentProfile(Model):
    """„Ce știi tu”: scris de părinte. Toate câmpurile sunt opționale, dar măcar unul trebuie completat."""

    age: int | None = Field(default=None, ge=2, le=17)
    likes: str = Field(default="", max_length=500)        # ce îi place
    encourage: str = Field(default="", max_length=500)    # ce vrei să încurajezi
    avoid: list[Avoid] = Field(default_factory=list, max_length=len(Avoid))
    avoid_more: str = Field(default="", max_length=500)   # ce să mai evite, cu vorbele părintelui
    sensitive: str = Field(default="", max_length=500)    # ce îl sperie sau îl supără
    notes: str = Field(default="", max_length=1000)
    traits: dict[Trait, Level] = Field(default_factory=dict)

    @model_validator(mode="after")
    def _not_empty(self) -> ParentProfile:
        texts = (self.likes, self.encourage, self.avoid_more, self.sensitive, self.notes)
        if self.age is None and not self.avoid and not self.traits and not any(text.strip() for text in texts):
            raise ValueError("Scrie măcar un lucru despre copil.")
        return self


class ParentProfileOut(Model):
    profile: ParentProfile
    updated_at: datetime
    updated_by: str | None = None      # numele tutorelui


class CompareKind(StrEnum):
    AGREES = "AGREES"      # amândoi spun același lucru
    DIFFERS = "DIFFERS"    # spun lucruri diferite
    NEW = "NEW"            # AI-ul a observat ceva ce părintele nu a scris


class CompareNote(Model):
    kind: CompareKind
    text: str = Field(min_length=1, max_length=300)


class KidProfilesOut(Model):
    """`GET /kids/{kid_id}/profiles`: cele două profiluri și „Unde diferă”. Doar tutorii.

    `PUT /kids/{kid_id}/parent-profile` (corp `ParentProfile`) întoarce același răspuns.
    """

    parent: ParentProfileOut | None
    ai: KidProfileOut | None
    compare: list[CompareNote]


# ------------------------------------------------------------- limitele agentului


class AgentSettingsOut(Model):
    """`GET /kids/{kid_id}/agent`."""

    enabled: bool
    min_minutes: int | None
    max_minutes: int | None
    max_tier: int
    has_parent_profile: bool           # false: nu se poate porni încă


class AgentSettingsUpdate(Model):
    """`PUT /kids/{kid_id}/agent`, tot conținutul. 409 la pornire fără profilul părintelui."""

    enabled: bool
    min_minutes: AgentMinutes | None = None
    max_minutes: AgentMinutes | None = None
    max_tier: Literal[1, 2, 3]

    @model_validator(mode="after")
    def _range(self) -> AgentSettingsUpdate:
        if (self.min_minutes is None) != (self.max_minutes is None):
            raise ValueError("Pune și minimul, și maximul de minute, sau niciunul.")
        if self.min_minutes is not None and self.max_minutes is not None and self.min_minutes > self.max_minutes:
            raise ValueError("Minimul de minute nu poate fi mai mare decât maximul.")
        return self


# ------------------------------------------------------------- jurnalul


class AgentActionKind(StrEnum):
    ALLOW = "ALLOW"        # a răspuns „Da” la o cerere
    DENY = "DENY"          # a răspuns „Nu” sau a blocat ce nu se potrivește
    ADD = "ADD"            # a pus singur ceva în lista copilului
    MINUTES = "MINUTES"
    TIER = "TIER"


class AgentActionState(StrEnum):
    ACTIVE = "ACTIVE"
    UNDONE = "UNDONE"          # un părinte a apăsat „Întoarce”
    REPLACED = "REPLACED"      # un părinte a hotărât altceva între timp


class AgentActionOut(Model):
    id: str
    kind: AgentActionKind
    item: ItemOut | None = None        # ținta, la ALLOW, DENY și ADD
    from_value: int | None = None      # minutele sau treapta dinainte; None = fără limită
    to_value: int | None = None
    reason: str
    state: AgentActionState
    can_undo: bool
    seen: bool
    created_at: datetime


class AgentActionsOut(Model):
    """`GET /kids/{kid_id}/agent/actions`: cele mai noi întâi, cel mult 100, din ultimele 30 de zile.

    `POST …/actions/seen`: le-am văzut. `POST …/actions/{id}/undo`: starea veche revine (409 dacă nu mai e ACTIVE).
    """

    items: list[AgentActionOut]
