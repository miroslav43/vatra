"""Autentificarea pe dispozitiv.

Tokenul (`secrets.token_urlsafe(32)`) ajunge doar pe telefon; serverul păstrează
HMAC-SHA256 al lui, cu DEVICE_TOKEN_SECRET, și îl poate revoca (`revoked_at`).
"""

from __future__ import annotations

import hashlib
import hmac
import secrets
from datetime import timedelta

from fastapi import Depends, Header, HTTPException, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import ConfigError, settings
from app.db import Device, Member, get_db, utcnow

TOKEN_BYTES = 32
# last_seen_at se scrie cel mult o dată pe minut, nu la fiecare cerere de polling.
LAST_SEEN_RESOLUTION = timedelta(seconds=60)
_BEARER = "bearer"

_MISSING_TOKEN = "Lipsește tokenul dispozitivului. Intră din nou în cont sau cu un cod de invitație."
_INVALID_TOKEN = "Acest dispozitiv nu mai e conectat la familie. Intră din nou în cont sau cu un cod de invitație."


def hash_token(token: str) -> str:
    secret = settings.device_token_secret
    if not secret:
        raise ConfigError("Lipsește variabila de mediu DEVICE_TOKEN_SECRET.")
    return hmac.new(secret.encode(), token.encode(), hashlib.sha256).hexdigest()


def issue_device_token() -> tuple[str, str]:
    """Întoarce (token, hash): tokenul pleacă la telefon, hash-ul intră în devices."""
    token = secrets.token_urlsafe(TOKEN_BYTES)
    return token, hash_token(token)


def _find_device(db: Session, token: str) -> Device | None:
    if not token:
        return None
    return db.scalar(
        select(Device).where(Device.token_hash == hash_token(token), Device.revoked_at.is_(None))
    )


def get_member_from_token(db: Session, token: str) -> Member | None:
    """Folosit de rutele REST și de WebSocket. Nu scrie nimic."""
    device = _find_device(db, token)
    if device is None:
        return None
    return db.get(Member, device.member_id)


def _unauthorized(detail: str) -> HTTPException:
    return HTTPException(
        status_code=status.HTTP_401_UNAUTHORIZED,
        detail=detail,
        headers={"WWW-Authenticate": "Bearer"},
    )


def _bearer_token(authorization: str | None) -> str:
    if not authorization or not authorization.strip():
        raise _unauthorized(_MISSING_TOKEN)
    scheme, _, token = authorization.strip().partition(" ")
    if scheme.lower() != _BEARER or not token.strip():
        raise _unauthorized(_INVALID_TOKEN)
    return token.strip()


def _authenticate(db: Session, authorization: str | None) -> Device:
    device = _find_device(db, _bearer_token(authorization))
    if device is None:
        raise _unauthorized(_INVALID_TOKEN)
    now = utcnow()
    if device.last_seen_at is None or now - device.last_seen_at >= LAST_SEEN_RESOLUTION:
        device.last_seen_at = now
        db.commit()
    return device


def current_device(
    authorization: str | None = Header(default=None),
    db: Session = Depends(get_db),
) -> Device:
    """Dependență pentru rutele care lucrează pe dispozitiv (ex. push-token)."""
    return _authenticate(db, authorization)


def current_member(
    authorization: str | None = Header(default=None),
    db: Session = Depends(get_db),
) -> Member:
    """Dependență pentru toate rutele cu `Authorization: Bearer <token>`; 401 altfel."""
    device = _authenticate(db, authorization)
    member = db.get(Member, device.member_id)
    if member is None:
        raise _unauthorized(_INVALID_TOKEN)
    return member
