"""Contractele DNS-ului de familie (`/shield/dns-token`); oglinda Android: `core/model/DnsContracts.kt`."""

from __future__ import annotations

from datetime import datetime

from app.contracts import Model


class DnsTokenCreated(Model):
    """Adresa DoH completă, cu tokenul în ea; se arată o singură dată (serverul păstrează doar HMAC-ul)."""

    url: str
    created_at: datetime


class DnsTokenStatus(Model):
    active: bool
    created_at: datetime | None = None
