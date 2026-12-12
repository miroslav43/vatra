"""Tokenurile DNS-ului de familie: emiterea, starea, revocarea și verificarea.

Tokenul (`secrets.token_urlsafe(32)`, 43 de caractere) stă în URL-ul DoH, fiindcă browserele nu pot
trimite antete de autentificare. Serverul păstrează doar HMAC-SHA256 al lui (`auth.hash_token`, ca
la dispozitive). Un singur token activ pe om: unul nou îl revocă pe cel vechi, sub un lock
consultativ pe om (două cereri simultane nu lasă două tokenuri active).
"""

from __future__ import annotations

import re
import secrets

from sqlalchemy import select, text, update
from sqlalchemy.orm import Session

from app.api.auth import hash_token
from app.config_dns import dns_settings
from app.db import Device, new_id, session_scope, utcnow
from app.db_dns import DnsToken

TOKEN_BYTES = 32
TOKEN_ID_PREFIX = "dnt"
DOH_PATH = "/v1/dns/{token}/dns-query"
# Forma unui token emis de noi; orice altceva nu ajunge nici măcar la bază.
_TOKEN_SHAPE = re.compile(r"[A-Za-z0-9_-]{32,64}")
_LOCK_SQL = text("SELECT pg_advisory_xact_lock(hashtext(:key))")


def doh_url(token: str) -> str:
    return dns_settings.public_base_url + DOH_PATH.format(token=token)


def active_token(db: Session, member_id: str) -> DnsToken | None:
    return db.scalar(
        select(DnsToken).where(DnsToken.member_id == member_id, DnsToken.revoked_at.is_(None))
    )


def _revoke_all(db: Session, member_id: str) -> int:
    result = db.execute(
        update(DnsToken)
        .where(DnsToken.member_id == member_id, DnsToken.revoked_at.is_(None))
        .values(revoked_at=utcnow())
    )
    return result.rowcount or 0


def issue(db: Session, member_id: str) -> tuple[str, DnsToken]:
    """Revocă tokenul activ (dacă există) și emite unul nou. Apelantul face commit."""
    db.execute(_LOCK_SQL, {"key": f"dns_token:{member_id}"})
    _revoke_all(db, member_id)
    token = secrets.token_urlsafe(TOKEN_BYTES)
    row = DnsToken(
        id=new_id(TOKEN_ID_PREFIX), member_id=member_id, token_hash=hash_token(token), created_at=utcnow()
    )
    db.add(row)
    db.flush()
    return token, row


def revoke(db: Session, member_id: str) -> int:
    """Revocă tokenul activ; întoarce câte au fost revocate (0 sau 1). Apelantul face commit."""
    db.execute(_LOCK_SQL, {"key": f"dns_token:{member_id}"})
    return _revoke_all(db, member_id)


def token_key(token: str) -> str | None:
    """Id-ul rândului pentru un token activ, sau None. Folosit doar pentru limite.

    Tokenul e activ doar cât omul mai are un dispozitiv neieșit (după „Ieși” de pe toate, adresa
    DNS se oprește). Nu întoarce membrul: cererea DNS merge mai departe fără să știe al cui e.
    """
    if _TOKEN_SHAPE.fullmatch(token) is None:
        return None
    with session_scope() as db:
        has_device = (
            select(Device.id)
            .where(Device.member_id == DnsToken.member_id, Device.revoked_at.is_(None))
            .exists()
        )
        return db.scalar(
            select(DnsToken.id).where(
                DnsToken.token_hash == hash_token(token), DnsToken.revoked_at.is_(None), has_device
            )
        )
