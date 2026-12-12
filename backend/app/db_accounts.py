"""Tabelele conturilor: cu ce intră un om (nume de utilizator și parolă) și de unde e conectat.

Contul ține de membru, nu de telefon: pe un telefon nou, același om intră în același profil. Doar tabele NOI
(`create_all` nu adaugă coloane la cele existente); `app/db.py` importă modulul la final.

Parola e salvată doar ca scrypt, codul de recuperare doar ca HMAC. Numele de utilizator nu intră în loguri.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import ForeignKey, String
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ENUM_LENGTH, ID_LENGTH, NAME_LENGTH, TOKEN_HASH_LENGTH, Base, _member_fk, utcnow

USERNAME_LENGTH = 32
PASSWORD_HASH_LENGTH = 200


class Account(Base):
    """Cel mult un cont pe membru. La copii, contul îl face tutorele și nu are cod de recuperare."""

    __tablename__ = "accounts"

    member_id: Mapped[str] = _member_fk(primary_key=True)
    username: Mapped[str] = mapped_column(String(USERNAME_LENGTH), unique=True)   # litere mici
    password_hash: Mapped[str] = mapped_column(String(PASSWORD_HASH_LENGTH))
    recovery_hash: Mapped[str | None] = mapped_column(String(TOKEN_HASH_LENGTH))
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    password_changed_at: Mapped[datetime] = mapped_column(default=utcnow)


class AccountDevice(Base):
    """Eticheta unui telefon sau browser intrat cu contul. Cele intrate cu invitație nu au rând aici."""

    __tablename__ = "account_devices"

    device_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("devices.id", ondelete="CASCADE"), primary_key=True
    )
    kind: Mapped[str] = mapped_column(String(ENUM_LENGTH))
    label: Mapped[str] = mapped_column(String(NAME_LENGTH))
