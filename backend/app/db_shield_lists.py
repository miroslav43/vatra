"""Tabelul nou al scutului: din ce listă vine fiecare domeniu blocat cu `source=LIST`.

`domain_verdicts` are un singur rând pe domeniu și nu spune din ce listă vine; aici stă
apartenența (listă, domeniu), completată de seed pentru fiecare fișier din `seed/shield/` și
ținută la zi de sincronizarea ONJN. `origin` spune dacă intrarea vine din fișierele livrate
și în aplicația Android (SEED) sau a apărut după, prin sincronizare (SYNC): telefonul are deja
în assets doar intrările SEED, deci pe celelalte le primește prin `GET /shield/lists`.

Ca orice tabel al scutului, nu are nicio coloană despre membri.
"""

from __future__ import annotations

from datetime import datetime
from enum import StrEnum

from sqlalchemy import Index, String
from sqlalchemy.orm import Mapped, mapped_column

from app.contracts import DOMAIN_MAX_LENGTH
from app.db import ENUM_LENGTH, Base, utcnow

LIST_NAME_LENGTH = 32


class ListOrigin(StrEnum):
    SEED = "SEED"  # din fișierele din repo, aceleași ca assets/shield/ de pe telefon
    SYNC = "SYNC"  # adăugat de sincronizarea ONJN, după fișierele din repo


class ShieldListMembership(Base):
    __tablename__ = "shield_list_entries"
    __table_args__ = (Index("ix_shield_list_entries_domain", "domain"),)

    list_name: Mapped[str] = mapped_column(String(LIST_NAME_LENGTH), primary_key=True)
    domain: Mapped[str] = mapped_column(String(DOMAIN_MAX_LENGTH), primary_key=True)
    origin: Mapped[str] = mapped_column(String(ENUM_LENGTH), default=ListOrigin.SEED.value)
    added_at: Mapped[datetime] = mapped_column(default=utcnow)
