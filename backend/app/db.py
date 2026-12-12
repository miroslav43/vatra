"""Baza de date: motorul, sesiunile și toate tabelele (zona familiei și scutul).

SQLAlchemy 2.0, sincron, cu psycopg 3. Zona privată nu are tabele.
Coloanele de tip enumerare țin ca text valorile din `app.contracts`
(Role, SignalType, IncidentState, DeliveryStatus, GateDecision, Category, VerdictSource).
"""

from __future__ import annotations

from collections.abc import Iterator
from contextlib import contextmanager
from datetime import datetime, timezone
from enum import StrEnum
from typing import Any
from uuid import uuid4

from sqlalchemy import (
    Boolean,
    DateTime,
    Engine,
    Float,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    create_engine,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker

from app.config import ConfigError, settings
from app.contracts import DOMAIN_MAX_LENGTH

ID_LENGTH = 80
ENUM_LENGTH = 32
NAME_LENGTH = 100
TIME_ZONE_LENGTH = 64
INVITE_CODE_LENGTH = 32
TOKEN_HASH_LENGTH = 64
APPEAL_REASON_LENGTH = 500
DEFAULT_TIME_ZONE = "Europe/Bucharest"

# Cheia lock-ului consultativ care serializează create_all între api, worker și seed.
_INIT_LOCK_KEY = 0x7661747261


def new_id(prefix: str) -> str:
    return f"{prefix}_{uuid4().hex[:12]}"


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class OutboxKind(StrEnum):
    PUSH = "PUSH"
    ESCALATE = "ESCALATE"
    KID_PUSH = "KID_PUSH"  # zona copilului: notificare generică unui tutore, fără Delivery
    FAMILY_PUSH = "FAMILY_PUSH"  # ceva s-a schimbat în familie: notificare generică unui om, fără Delivery


class OutboxStatus(StrEnum):
    PENDING = "PENDING"
    DONE = "DONE"
    FAILED = "FAILED"
    CANCELLED = "CANCELLED"


class AppealStatus(StrEnum):
    OPEN = "OPEN"
    RESOLVED = "RESOLVED"  # nefolosit; rămâne pentru rândurile vechi
    ACCEPTED = "ACCEPTED"  # recenzentul a deblocat domeniul (ALLOW)
    REJECTED = "REJECTED"  # recenzentul l-a lăsat blocat (BLOCK)


# ------------------------------------------------------------------ motorul


def _database_url() -> str:
    url = settings.database_url
    if not url:
        raise ConfigError("Lipsește variabila de mediu DATABASE_URL (vezi infra/.env.example).")
    for prefix in ("postgresql://", "postgres://"):
        if url.startswith(prefix):
            return "postgresql+psycopg://" + url[len(prefix):]
    return url


# hide_parameters: valorile din SQL nu apar în mesajele de eroare și deci nici în loguri.
engine: Engine = create_engine(_database_url(), pool_pre_ping=True, hide_parameters=True)
SessionLocal: sessionmaker[Session] = sessionmaker(
    bind=engine, autoflush=False, expire_on_commit=False
)


class Base(DeclarativeBase):
    type_annotation_map = {datetime: DateTime(timezone=True)}


def get_db() -> Iterator[Session]:
    """Dependență FastAPI: o sesiune pe cerere. Ruta face singură commit."""
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()


@contextmanager
def session_scope() -> Iterator[Session]:
    """Pentru worker și scripturi: commit la final, rollback la eroare."""
    db = SessionLocal()
    try:
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def init_db() -> None:
    """Creează tabelele lipsă. Lock-ul evită cursa când api și worker pornesc deodată."""
    with engine.begin() as conn:
        conn.execute(text("SELECT pg_advisory_xact_lock(:key)"), {"key": _INIT_LOCK_KEY})
        Base.metadata.create_all(conn)


def _member_fk(*, nullable: bool = False, index: bool = True, primary_key: bool = False) -> Any:
    return mapped_column(
        String(ID_LENGTH),
        ForeignKey("members.id", ondelete="CASCADE"),
        nullable=nullable,
        index=index and not primary_key,
        primary_key=primary_key,
    )


# ------------------------------------------------------- familia și accesul


class Family(Base):
    __tablename__ = "families"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    name: Mapped[str] = mapped_column(String(NAME_LENGTH))
    time_zone: Mapped[str] = mapped_column(String(TIME_ZONE_LENGTH), default=DEFAULT_TIME_ZONE)


class Member(Base):
    __tablename__ = "members"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    family_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("families.id", ondelete="CASCADE"), index=True
    )
    display_name: Mapped[str] = mapped_column(String(NAME_LENGTH))
    role: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    is_minor: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class Device(Base):
    __tablename__ = "devices"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    member_id: Mapped[str] = _member_fk()
    token_hash: Mapped[str] = mapped_column(String(TOKEN_HASH_LENGTH), unique=True)
    push_token: Mapped[str | None] = mapped_column(Text)
    last_seen_at: Mapped[datetime | None]
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    revoked_at: Mapped[datetime | None]


class SupportLink(Base):
    __tablename__ = "support_links"

    supported_id: Mapped[str] = _member_fk(primary_key=True)
    helper_id: Mapped[str] = _member_fk(primary_key=True)
    priority: Mapped[int] = mapped_column(Integer, default=1)
    active: Mapped[bool] = mapped_column(Boolean, default=True)


class ConsentGrant(Base):
    __tablename__ = "consent_grants"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    owner_id: Mapped[str] = _member_fk()
    recipient_id: Mapped[str] = _member_fk()
    signal_type: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    auto_send: Mapped[bool] = mapped_column(Boolean, default=False)
    version: Mapped[int] = mapped_column(Integer, default=1)
    expires_at: Mapped[datetime | None]
    revoked_at: Mapped[datetime | None]
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class Invite(Base):
    __tablename__ = "invites"

    code: Mapped[str] = mapped_column(String(INVITE_CODE_LENGTH), primary_key=True)
    family_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("families.id", ondelete="CASCADE"), index=True
    )
    role: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    display_name: Mapped[str] = mapped_column(String(NAME_LENGTH))
    member_id: Mapped[str | None] = _member_fk(nullable=True)
    expires_at: Mapped[datetime | None]
    max_uses: Mapped[int | None] = mapped_column(Integer)
    uses: Mapped[int] = mapped_column(Integer, default=0)


# ------------------------------------------- semnale, incidente, livrări


class Signal(Base):
    """Exact câmpurile semnalului (SIGNAL_FIELDS), nimic altceva."""

    __tablename__ = "signals"

    signal_id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    type: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    subject_id: Mapped[str] = _member_fk()
    situation: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))
    urgency: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))
    grant_id: Mapped[str | None] = mapped_column(
        String(ID_LENGTH), ForeignKey("consent_grants.id", ondelete="CASCADE")
    )
    grant_version: Mapped[int | None] = mapped_column(Integer)
    active: Mapped[bool | None] = mapped_column(Boolean)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class Incident(Base):
    __tablename__ = "incidents"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    signal_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("signals.signal_id", ondelete="CASCADE"), unique=True
    )
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    assigned_helper_id: Mapped[str] = _member_fk()
    opened_at: Mapped[datetime] = mapped_column(default=utcnow)
    accepted_at: Mapped[datetime | None]
    closed_at: Mapped[datetime | None]


class Delivery(Base):
    __tablename__ = "deliveries"
    __table_args__ = (
        UniqueConstraint("request_id", "recipient_id", name="uq_deliveries_request_recipient"),
    )

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    signal_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("signals.signal_id", ondelete="CASCADE"), index=True
    )
    recipient_id: Mapped[str] = _member_fk()
    status: Mapped[str] = mapped_column(String(ENUM_LENGTH), default="PENDING")
    request_id: Mapped[str] = mapped_column(String(ID_LENGTH))
    updated_at: Mapped[datetime] = mapped_column(default=utcnow, onupdate=utcnow)


class Outbox(Base):
    __tablename__ = "outbox"
    __table_args__ = (Index("ix_outbox_status_run_after", "status", "run_after"),)

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    payload: Mapped[dict[str, Any]] = mapped_column(JSONB, default=dict)
    status: Mapped[str] = mapped_column(String(ENUM_LENGTH), default=OutboxStatus.PENDING.value)
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    run_after: Mapped[datetime] = mapped_column(default=utcnow)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class JournalEntry(Base):
    """Jurnalul titularului. `signal_id` fără cheie străină: respingerile nu ajung în signals."""

    __tablename__ = "journal_entries"
    __table_args__ = (Index("ix_journal_owner_created", "owner_id", "created_at"),)

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    owner_id: Mapped[str] = _member_fk(index=False)
    signal_id: Mapped[str | None] = mapped_column(String(ID_LENGTH))
    signal_type: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    recipient_id: Mapped[str | None] = _member_fk(nullable=True)
    fields: Mapped[list[str]] = mapped_column(JSONB, default=list)
    grant_version: Mapped[int | None] = mapped_column(Integer)
    decision: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    reason: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


# ------------------------------------------------- scutul (fără membri)


class DomainVerdict(Base):
    __tablename__ = "domain_verdicts"

    domain: Mapped[str] = mapped_column(String(DOMAIN_MAX_LENGTH), primary_key=True)
    category: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    confidence: Mapped[float] = mapped_column(Float)
    source: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    decided_at: Mapped[datetime] = mapped_column(default=utcnow)
    expires_at: Mapped[datetime | None]


class DomainAppeal(Base):
    __tablename__ = "domain_appeals"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    domain: Mapped[str] = mapped_column(String(DOMAIN_MAX_LENGTH), index=True)
    reason: Mapped[str] = mapped_column(String(APPEAL_REASON_LENGTH), default="")
    status: Mapped[str] = mapped_column(String(ENUM_LENGTH), default=AppealStatus.OPEN.value)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


# Tabelele noi din coloana „Țintă”, fiecare în modulul lui (create_all și seed --reset le văd).
from app import db_plans  # noqa: E402,F401
from app import db_dns  # noqa: E402,F401
from app import db_shield_lists  # noqa: E402,F401
from app import db_availability  # noqa: E402,F401
from app import db_connection  # noqa: E402,F401
from app import db_kids  # noqa: E402,F401  (zona copilului)
from app import db_agent  # noqa: E402,F401  (agentul familiei)
from app import db_phone  # noqa: E402,F401  (telefonul copilului)
from app import db_accounts  # noqa: E402,F401  (conturile)
