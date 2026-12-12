"""Autentificarea recenzentului de contestații: un singur token, `REVIEW_TOKEN`, în antet.

- `REVIEW_TOKEN` gol → rutele de recenzie răspund 404 (funcția e oprită pe server);
- tokenul vine doar în `Authorization: Bearer …` (niciodată în URL), comparat în timp constant;
- încercările greșite se numără pe client (`ratelimit.ClientLimit`, ca la codurile de invitație):
  după 10 în 15 minute de pe aceeași adresă, 429 până iese fereastra, chiar și cu tokenul bun.
Tokenul nu se loghează; logul are doar faptul că o încercare a fost greșită.
"""

from __future__ import annotations

import hashlib
import hmac
import logging

from fastapi import HTTPException, Request, status

from app.api.ratelimit import ClientLimit, SlidingWindowLimiter, client_keys
from app.config_shield import REVIEW_TOKEN_MAX_LENGTH, shield_settings

log = logging.getLogger("vatra.review.auth")

_BEARER = "bearer "
NOT_FOUND = "Not Found"
BAD_TOKEN = "Tokenul de recenzent lipsește sau nu e bun."

# 10 tokenuri greșite în 15 minute pe adresă (30 pe o alocare IPv6 /48), ca la invitații.
review_failures = ClientLimit(
    SlidingWindowLimiter(limit=10, window_s=15 * 60), SlidingWindowLimiter(limit=30, window_s=15 * 60)
)


def _digest(value: str) -> bytes:
    return hashlib.sha256(value.encode("utf-8")).digest()


def _presented(request: Request) -> str | None:
    header = request.headers.get("authorization", "")
    if not header.lower().startswith(_BEARER):
        return None
    token = header[len(_BEARER):].strip()
    return token if 0 < len(token) <= REVIEW_TOKEN_MAX_LENGTH else None


def require_reviewer(request: Request) -> None:
    """Dependență FastAPI pentru rutele `/v1/review/*` (API-ul, nu fișierele paginii)."""
    expected = shield_settings.review_token
    if expected is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, NOT_FOUND)
    keys = client_keys(request)
    review_failures.refuse_if_blocked(keys)
    presented = _presented(request)
    if presented is None or not hmac.compare_digest(_digest(presented), _digest(expected)):
        review_failures.record(keys)
        log.warning("review.auth_failed")
        raise HTTPException(
            status.HTTP_401_UNAUTHORIZED, BAD_TOKEN, headers={"WWW-Authenticate": "Bearer"}
        )
