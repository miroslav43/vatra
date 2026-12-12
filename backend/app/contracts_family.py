"""Contractul pentru „Familia mea”: invitațiile trimise, numele și rolul meu, ieșirea din familie (WP-K2)."""

from __future__ import annotations

from datetime import datetime

from pydantic import Field

from app.contracts import Model, Role


class InviteItem(Model):
    """O invitație încă bună. Adulții văd și codul, ca să îl poată trimite din nou."""

    code: str
    role: Role
    display_name: str
    expires_at: datetime | None = None


class MeUpdate(Model):
    """`PATCH /me`: doar câmpurile trimise se schimbă. Rolul, doar între ADULT și ELDER."""

    display_name: str | None = Field(default=None, min_length=1, max_length=100)
    role: Role | None = None
