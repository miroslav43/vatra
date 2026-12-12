"""Limite simple de încercări, în memoria procesului (API-ul rulează într-un singur proces).

Folosite pe rutele fără token: `POST /invites/{code}/accept` (încercările greșite, ca un cod
să nu poată fi ghicit) și `POST /families` (crearea de familii în masă). Cheia e adresa IP a
clientului; în spatele nginx (portul API-ului e legat doar la 127.0.0.1 pe VM, deci vine de pe
o adresă privată) se ia din `X-Real-IP`. IP-ul nu se loghează.
"""

from __future__ import annotations

import ipaddress
import threading
import time
from collections import deque
from dataclasses import dataclass, field

from fastapi import HTTPException, Request, status

TOO_MANY = "Prea multe încercări. Încearcă din nou peste câteva minute."
_MAX_KEYS = 10_000  # peste atât, cheile cele mai vechi se uită (memorie mărginită)


@dataclass
class SlidingWindowLimiter:
    """Cel mult `limit` evenimente pe cheie într-o fereastră de `window_s` secunde."""

    limit: int
    window_s: float
    _hits: dict[str, deque[float]] = field(default_factory=dict)
    _lock: threading.Lock = field(default_factory=threading.Lock)

    def _recent(self, key: str, now: float) -> deque[float]:
        hits = self._hits.get(key)
        if hits is None:
            return deque()
        while hits and now - hits[0] >= self.window_s:
            hits.popleft()
        if not hits:
            self._hits.pop(key, None)
        return hits

    def blocked(self, key: str) -> bool:
        with self._lock:
            return len(self._recent(key, time.monotonic())) >= self.limit

    def hit(self, key: str) -> None:
        with self._lock:
            now = time.monotonic()
            hits = self._recent(key, now)
            if not hits:
                if len(self._hits) >= _MAX_KEYS:
                    self._hits.pop(next(iter(self._hits)))
                self._hits[key] = hits
            hits.append(now)

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()


def client_key(request: Request) -> str:
    """IP-ul clientului; `X-Real-IP` contează doar dacă cererea vine de pe o adresă privată
    (nginx de pe același VM sau rețeaua Docker), altfel oricine l-ar putea falsifica."""
    peer = request.client.host if request.client else ""
    try:
        trusted = ipaddress.ip_address(peer).is_private
    except ValueError:
        trusted = False
    forwarded = request.headers.get("x-real-ip", "").strip()
    if trusted and forwarded:
        try:
            return str(ipaddress.ip_address(forwarded))
        except ValueError:
            return peer
    return peer


def refuse_if_blocked(limiter: SlidingWindowLimiter, key: str) -> None:
    if limiter.blocked(key):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, TOO_MANY)


# 10 coduri greșite în 15 minute de pe aceeași adresă; 5 familii noi pe oră.
invite_failures = SlidingWindowLimiter(limit=10, window_s=15 * 60)
family_creations = SlidingWindowLimiter(limit=5, window_s=60 * 60)
