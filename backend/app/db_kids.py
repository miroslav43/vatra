"""Tabelele zonei copilului (docs/plans/WP-K0-copii.md): TV, extensia de browser, istoricul, profilul.

Doar tabele NOI (`create_all` nu adaugă coloane la cele existente); `app/db.py` importă modulul la final.
Zona e doar pentru membrii cu `is_minor`. Accesul îl dă rândul din `kid_guardians`, nu rolul ADULT.

`kid_events` e singurul loc din Vatra unde stă conținut văzut de un om: 30 de zile, doar după ce copilul
a văzut informarea (`kid_settings.notice_version`), șters oricând de părinte.
"""

from __future__ import annotations

from datetime import date, datetime
from typing import Any

from sqlalchemy import (
    BigInteger,
    Boolean,
    Date,
    ForeignKey,
    Identity,
    Index,
    Integer,
    String,
    UniqueConstraint,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ENUM_LENGTH, ID_LENGTH, NAME_LENGTH, TOKEN_HASH_LENGTH, Base, _member_fk, utcnow

TARGET_LENGTH = 253      # id de video, id de canal sau domeniu
TITLE_LENGTH = 300
URL_LENGTH = 500
QUERY_LENGTH = 200
PIN_HASH_LENGTH = 200


def _device_fk(*, primary_key: bool = False, nullable: bool = False) -> Any:
    return mapped_column(
        String(ID_LENGTH),
        ForeignKey("devices.id", ondelete="CASCADE" if primary_key else "SET NULL"),
        primary_key=primary_key,
        nullable=nullable,
    )


class KidGuardian(Base):
    """Cine vede zona copilului. Primul tutore e adultul care a creat familia (sau profilul copilului)."""

    __tablename__ = "kid_guardians"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    guardian_id: Mapped[str] = _member_fk(primary_key=True)
    consent_version: Mapped[int] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidGuardianOffer(Base):
    """Un tutore îi propune altui adult să fie și el tutore. Până acceptă singur, după acord, nu vede nimic."""

    __tablename__ = "kid_guardian_offers"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    member_id: Mapped[str] = _member_fk(primary_key=True)
    offered_by: Mapped[str] = _member_fk(index=False)      # nu mai e tutore: propunerea nu mai e valabilă
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidSettings(Base):
    __tablename__ = "kid_settings"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    tier: Mapped[int] = mapped_column(Integer, default=1)
    daily_minutes: Mapped[int | None] = mapped_column(Integer)           # None = fără limită
    pin_hash: Mapped[str | None] = mapped_column(String(PIN_HASH_LENGTH))  # scrypt, „Pauză pentru adulți”
    notice_version: Mapped[int | None] = mapped_column(Integer)          # ce informare a văzut copilul
    notice_at: Mapped[datetime | None]
    created_here: Mapped[bool] = mapped_column(Boolean, default=False)   # membru făcut din „Copiii mei”
    updated_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidDevice(Base):
    """TV-ul, browserul sau telefonul copilului: eticheta unui rând din `devices`."""

    __tablename__ = "kid_devices"

    device_id: Mapped[str] = _device_fk(primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    label: Mapped[str] = mapped_column(String(NAME_LENGTH))
    paused_until: Mapped[datetime | None]                                # „Pauză pentru adulți”
    uninstall_hash: Mapped[str | None] = mapped_column(String(TOKEN_HASH_LENGTH), unique=True)
    removed_at: Mapped[datetime | None]                                  # extensia a fost dezinstalată
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class PairCode(Base):
    """Codul arătat de TV sau de extensie: 10 minute, o singură folosire. Codul și secretul, doar ca hash."""

    __tablename__ = "pair_codes"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    code_hash: Mapped[str] = mapped_column(String(TOKEN_HASH_LENGTH), unique=True)
    poll_hash: Mapped[str] = mapped_column(String(TOKEN_HASH_LENGTH), unique=True)
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    label: Mapped[str] = mapped_column(String(NAME_LENGTH))
    kid_id: Mapped[str | None] = _member_fk(nullable=True)               # pus când părintele scrie codul
    claimed_by: Mapped[str | None] = _member_fk(nullable=True, index=False)
    expires_at: Mapped[datetime] = mapped_column(index=True)
    used_at: Mapped[datetime | None]                                     # tokenul a plecat la dispozitiv
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidApproval(Base):
    """Ce a permis sau a blocat un tutore: video, canal sau site, cu tema aleasă de om."""

    __tablename__ = "kid_approvals"
    __table_args__ = (UniqueConstraint("kid_id", "kind", "target", name="uq_kid_approvals_target"),)

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    target: Mapped[str] = mapped_column(String(TARGET_LENGTH))
    decision: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    topic: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))
    decided_by: Mapped[str | None] = _member_fk(nullable=True, index=False)
    updated_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidRequest(Base):
    """„Cer voie”: cererea copilului, până răspunde un tutore. Cel mult una OPEN pe țintă."""

    __tablename__ = "kid_requests"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    target: Mapped[str] = mapped_column(String(TARGET_LENGTH))
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    answered_at: Mapped[datetime | None]
    answered_by: Mapped[str | None] = _member_fk(nullable=True, index=False)


Index(
    "uq_kid_requests_open",
    KidRequest.kid_id,
    KidRequest.kind,
    KidRequest.target,
    unique=True,
    postgresql_where=KidRequest.state == "OPEN",
)


class YoutubeItem(Base):
    """Datele publice ale unui video sau canal, cel mult 30 de zile fără reîmprospătare."""

    __tablename__ = "youtube_items"

    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH), primary_key=True)   # VIDEO sau CHANNEL
    youtube_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    title: Mapped[str] = mapped_column(String(TITLE_LENGTH))
    channel_id: Mapped[str | None] = mapped_column(String(64))
    channel_title: Mapped[str | None] = mapped_column(String(TITLE_LENGTH))
    image_url: Mapped[str | None] = mapped_column(String(URL_LENGTH))
    duration_s: Mapped[int | None] = mapped_column(Integer)
    embeddable: Mapped[bool | None] = mapped_column(Boolean)
    made_for_kids: Mapped[bool | None] = mapped_column(Boolean)               # None = nu știm → ca True
    fetched_at: Mapped[datetime] = mapped_column(default=utcnow, index=True)


class KidEvent(Base):
    """Ce a văzut, căutat sau deschis copilul. `event_id` vine de la client: retrimiterea nu dublează.

    La un video „Made for Kids” (sau necunoscut) `video_id` și `channel_id` rămân goale: doar minutele.
    """

    __tablename__ = "kid_events"
    __table_args__ = (
        UniqueConstraint("kid_id", "event_id", name="uq_kid_events_client_id"),
        Index("ix_kid_events_kid_at", "kid_id", "at"),
    )

    seq: Mapped[int] = mapped_column(BigInteger, Identity(), primary_key=True)
    kid_id: Mapped[str] = _member_fk(index=False)
    event_id: Mapped[str] = mapped_column(String(64))
    device_id: Mapped[str | None] = _device_fk(nullable=True)
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    at: Mapped[datetime]
    seconds: Mapped[int] = mapped_column(Integer, default=0)
    video_id: Mapped[str | None] = mapped_column(String(64))
    channel_id: Mapped[str | None] = mapped_column(String(64))
    query: Mapped[str | None] = mapped_column(String(QUERY_LENGTH))
    domain: Mapped[str | None] = mapped_column(String(TARGET_LENGTH))
    # WATCH: tema aleasă de tutore (KidTopic). SEARCH: tema grea a căutării (SearchTheme), doar pentru profil.
    topic: Mapped[str | None] = mapped_column(String(ENUM_LENGTH))


class KidAlert(Base):
    """Ceva grav: doar categoria și ora. Textul căutării nu se salvează nicăieri."""

    __tablename__ = "kid_alerts"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    category: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    seen_at: Mapped[datetime | None]


class KidThemeNotify(Base):
    """Tutorele a cerut notificarea săptămânală când temele grele din profil cresc mult. Implicit nu există."""

    __tablename__ = "kid_theme_notify"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    guardian_id: Mapped[str] = _member_fk(primary_key=True)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    last_sent_at: Mapped[datetime | None]   # profilul se reface zilnic; notificarea pleacă cel mult o dată la 7 zile


class KidProfile(Base):
    """Profilul săptămânal (JSON după `KidProfileContent`), cu cifrele din care a ieșit."""

    __tablename__ = "kid_profiles"
    __table_args__ = (UniqueConstraint("kid_id", "week_start", name="uq_kid_profiles_week"),)

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    week_start: Mapped[date] = mapped_column(Date)
    source: Mapped[str] = mapped_column(String(ENUM_LENGTH))   # AI sau RULES
    content: Mapped[dict[str, Any]] = mapped_column(JSONB)
    reply: Mapped[str | None] = mapped_column(String(TITLE_LENGTH))  # răspunsul copilului (treapta 3)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidTierAdvice(Base):
    """Propunerea de schimbare a treptei. Se aplică doar după „Da” de la un tutore."""

    __tablename__ = "kid_tier_advice"

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    kid_id: Mapped[str] = _member_fk()
    from_tier: Mapped[int] = mapped_column(Integer)
    to_tier: Mapped[int] = mapped_column(Integer)
    reason: Mapped[str] = mapped_column(String(TITLE_LENGTH))
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))    # OPEN, ACCEPTED, DECLINED
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    answered_at: Mapped[datetime | None]
