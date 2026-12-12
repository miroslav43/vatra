"""Tabelele telefonului copilului (docs/plans/WP-K2-telefon.md): aplicațiile, minutele și mesajele periculoase.

Doar tabele NOI (`create_all` nu adaugă coloane la cele existente); `app/db.py` importă modulul la final. O aplicație
oprită sau lăsată e o decizie în `kid_approvals` (kind APP), ca un video; aici stă doar ce s-a aflat despre ea.
"""

from __future__ import annotations

from datetime import date, datetime

from sqlalchemy import Boolean, ForeignKey, Index, Integer, String
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ENUM_LENGTH, ID_LENGTH, NAME_LENGTH, Base, _member_fk, utcnow

PACKAGE_LENGTH = 200
APP_TITLE_LENGTH = 100
APP_REASON_LENGTH = 300
FRAGMENT_LENGTH = 500


class AppItem(Base):
    """Ce scrie pe pagina publică din Google Play. Nu spune al cui e telefonul. Se reîmprospătează la 30 de zile."""

    __tablename__ = "app_items"

    package: Mapped[str] = mapped_column(String(PACKAGE_LENGTH), primary_key=True)
    found: Mapped[bool] = mapped_column(Boolean)                  # false: nu are pagină în Google Play
    title: Mapped[str | None] = mapped_column(String(APP_TITLE_LENGTH))
    developer: Mapped[str | None] = mapped_column(String(APP_TITLE_LENGTH))
    category: Mapped[str] = mapped_column(String(ENUM_LENGTH))    # `AppCategory`
    genre: Mapped[str | None] = mapped_column(String(80))         # felul exact din Google Play, ex. GAME_ACTION
    pegi: Mapped[int | None] = mapped_column(Integer)
    description: Mapped[str | None] = mapped_column(String(1000))
    image_url: Mapped[str | None] = mapped_column(String(500))
    purchases: Mapped[bool] = mapped_column(Boolean, default=False)
    ads: Mapped[bool] = mapped_column(Boolean, default=False)
    fetched_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidApp(Base):
    """O aplicație de pe telefonul copilului și ce a ieșit din verificarea ei."""

    __tablename__ = "kid_apps"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    package: Mapped[str] = mapped_column(String(PACKAGE_LENGTH), primary_key=True)
    title: Mapped[str] = mapped_column(String(APP_TITLE_LENGTH))  # cum se numește pe telefon
    system: Mapped[bool] = mapped_column(Boolean, default=False)
    installed: Mapped[bool] = mapped_column(Boolean, default=True)
    state: Mapped[str] = mapped_column(String(ENUM_LENGTH))       # NEW, OK, CHECK sau PRIVATE (aplicație de ajutor: nu se arată)
    reason: Mapped[str | None] = mapped_column(String(APP_REASON_LENGTH))
    first_seen_at: Mapped[datetime] = mapped_column(default=utcnow)
    checked_at: Mapped[datetime | None]


class KidAppUsage(Base):
    """Secunde pe zi și aplicație. Fără ce s-a făcut în ea. 30 de zile."""

    __tablename__ = "kid_app_usage"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    device_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("devices.id", ondelete="CASCADE"), primary_key=True
    )
    day: Mapped[date] = mapped_column(primary_key=True)
    package: Mapped[str] = mapped_column(String(PACKAGE_LENGTH), primary_key=True)
    seconds: Mapped[int] = mapped_column(Integer)
    late_seconds: Mapped[int] = mapped_column(Integer, default=0)


class KidPhoneState(Base):
    """Ce permisiuni sunt pornite pe fiecare telefon al copilului."""

    __tablename__ = "kid_phone_state"

    device_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("devices.id", ondelete="CASCADE"), primary_key=True
    )
    kid_id: Mapped[str] = _member_fk()
    usage: Mapped[bool] = mapped_column(Boolean)
    overlay: Mapped[bool] = mapped_column(Boolean)
    messages: Mapped[bool] = mapped_column(Boolean)
    shield: Mapped[bool] = mapped_column(Boolean)
    reported_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidPhoneSettings(Base):
    """Acordul unui tutore pentru verificarea mesajelor. Fără rând = oprit."""

    __tablename__ = "kid_phone_settings"

    kid_id: Mapped[str] = _member_fk(primary_key=True)
    messages_enabled: Mapped[bool] = mapped_column(Boolean, default=False)
    consent_version: Mapped[int] = mapped_column(Integer)
    updated_by: Mapped[str | None] = mapped_column(
        String(ID_LENGTH), ForeignKey("members.id", ondelete="SET NULL"), nullable=True
    )
    updated_at: Mapped[datetime] = mapped_column(default=utcnow)


class KidMessageAlert(Base):
    """Ce a scris un străin, la o alertă confirmată de model. Se șterge odată cu alerta (30 de zile)."""

    __tablename__ = "kid_message_alerts"
    __table_args__ = (Index("ix_kid_message_alerts_kid_at", "kid_id", "created_at"),)

    alert_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("kid_alerts.id", ondelete="CASCADE"), primary_key=True
    )
    kid_id: Mapped[str] = _member_fk(index=False)
    package: Mapped[str] = mapped_column(String(PACKAGE_LENGTH))
    sender: Mapped[str] = mapped_column(String(NAME_LENGTH))
    fragment: Mapped[str] = mapped_column(String(FRAGMENT_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
