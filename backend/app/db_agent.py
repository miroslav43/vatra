"""Tabelele agentului familiei (docs/plans/WP-K1-agent.md): profilul scris de părinte, limitele, jurnalul AI.

Doar tabele NOI (`create_all` nu adaugă coloane la cele existente); `app/db.py` importă modulul la final.
Deciziile AI-ului pe o țintă stau tot în `kid_approvals`, cu `decided_by` gol; rândul ACTIVE din
`kid_agent_actions` spune că decizia e a lui. Un rând UNDONE sau REPLACED spune că un părinte a hotărât altfel:
AI-ul nu se mai atinge de ținta aceea. Cine scrie aici: doar `kids/agent/ledger.py`.
"""

from __future__ import annotations

from datetime import date, datetime
from typing import Any

from sqlalchemy import Boolean, ForeignKey, Index, Integer, String
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ENUM_LENGTH, ID_LENGTH, TOKEN_HASH_LENGTH, Base, _member_fk, utcnow

# Nu din db_kids: modulele de tabele se importă unul pe altul doar prin app/db.py, altfel ordinea importului contează.
TARGET_LENGTH = 253
REASON_LENGTH = 300


def _by() -> Any:
    """Tutorele care a schimbat ceva: dacă pleacă din familie, rândul copilului rămâne."""
    return mapped_column(String(ID_LENGTH), ForeignKey("members.id", ondelete="SET NULL"), nullable=True)


class KidAgentSettings(Base):
    """Limitele puse de părinte. Fără rând sau cu `enabled=false`, totul merge ca înainte de agent."""

    __tablename__ = "kid_agent_settings"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    enabled: Mapped[bool] = mapped_column(Boolean, default=False)
    min_minutes: Mapped[int | None] = mapped_column(Integer)      # ambele goale = AI-ul nu schimbă minutele
    max_minutes: Mapped[int | None] = mapped_column(Integer)
    max_tier: Mapped[int] = mapped_column(Integer, default=1)     # până unde poate urca singur
    limits_at: Mapped[datetime | None]                            # când s-au schimbat minutele minime sau maxime
    minutes_at: Mapped[datetime | None]                           # când a ales un tutore limita zilnică
    last_run_at: Mapped[datetime | None]                          # verificarea zilnică
    last_digest_at: Mapped[datetime | None]                       # cel mult o notificare pe zi
    updated_by: Mapped[str | None] = _by()
    updated_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidParentProfile(Base):
    """Ce știe părintele despre copil (JSON după `ParentProfile`). Copilul nu îl vede, doar află că există."""

    __tablename__ = "kid_parent_profiles"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    content: Mapped[dict[str, Any]] = mapped_column(JSONB)
    updated_by: Mapped[str | None] = _by()
    updated_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidProfileCompare(Base):
    """„Unde diferă”: profilul părintelui lângă cel făcut de AI. Doar pentru tutori, deci nu stă în `kid_profiles`."""

    __tablename__ = "kid_profile_compares"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    notes: Mapped[list[dict[str, Any]]] = mapped_column(JSONB)    # `CompareNote`
    profile_at: Mapped[datetime]                                  # `kid_profiles.created_at` comparat
    parent_at: Mapped[datetime]                                   # `kid_parent_profiles.updated_at` comparat
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class HelpTarget(Base):
    """Un video sau un site în care modelul a recunoscut un copil care cere ajutor: nu intră în niciun istoric.

    Doar o amprentă (copilul și ținta, împreună) și ziua: din rând nu se poate afla cine a cerut și nici ce.
    """

    __tablename__ = "help_targets"

    target_hash: Mapped[str] = mapped_column(String(TOKEN_HASH_LENGTH), primary_key=True)
    created_on: Mapped[date]


class KidAgentAction(Base):
    """Jurnalul: ce a hotărât AI-ul, de ce și ce era înainte, ca să se poată întoarce."""

    __tablename__ = "kid_agent_actions"
    __table_args__ = (Index("ix_kid_agent_actions_kid_at", "kid_id", "created_at"),)

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk(index=False)
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))                 # `AgentActionKind` sau HANDS_OFF (ledger.py)
    target_kind: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))   # gol la MINUTES și TIER
    target: Mapped[str | None] = mapped_column(String(TARGET_LENGTH))
    old: Mapped[dict[str, Any] | None] = mapped_column(JSONB)              # ex. {"minutes": 60}; None = nu era nimic
    new: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    reason: Mapped[str | None] = mapped_column(String(REASON_LENGTH))      # pentru părinte; se golește după 30 de zile
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))                # `AgentActionState` sau SUPERSEDED
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    closed_at: Mapped[datetime | None]
    closed_by: Mapped[str | None] = _by()
    seen_at: Mapped[datetime | None]


Index(
    "uq_kid_agent_actions_active",
    KidAgentAction.kid_id,
    KidAgentAction.target_kind,
    KidAgentAction.target,
    unique=True,
    postgresql_where=(KidAgentAction.state == "ACTIVE") & KidAgentAction.target.is_not(None),
)
