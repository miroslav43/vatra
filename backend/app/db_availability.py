"""Tabelul `availability`: când poate fi anunțat un om (fusul lui orar și orele de liniște).

Un rând pe membru, scris doar de el (`PUT /v1/me/availability`). Fără rând: fusul familiei și
nicio oră de liniște. Orele sunt text `HH:MM`, ora locală din fusul ales; intervalul poate trece
peste miezul nopții (22:00–08:00). Regula care le folosește e în `app/family/availability.py`.
Tabel nou, deci `create_all` îl creează și pe o bază existentă; `seed --reset` îl golește.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import ForeignKey, String
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ID_LENGTH, TIME_ZONE_LENGTH, Base, utcnow

CLOCK_LENGTH = 5  # "HH:MM"


class Availability(Base):
    __tablename__ = "availability"

    member_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("members.id", ondelete="CASCADE"), primary_key=True
    )
    time_zone: Mapped[str] = mapped_column(String(TIME_ZONE_LENGTH))
    quiet_from: Mapped[str | None] = mapped_column(String(CLOCK_LENGTH))
    quiet_to: Mapped[str | None] = mapped_column(String(CLOCK_LENGTH))
    updated_at: Mapped[datetime] = mapped_column(default=utcnow, onupdate=utcnow)
