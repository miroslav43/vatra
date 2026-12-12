"""Limite simple de încercări, în memoria procesului (API-ul rulează într-un singur proces).

Folosite pe rutele fără token: `POST /invites/{code}/accept` (încercările greșite, ca un cod
să nu poată fi ghicit) și `POST /families` (crearea de familii în masă). Cheia e adresa IP a
clientului, din `X-Real-IP`: nginx îl SUPRASCRIE cu `$remote_addr`, iar portul API-ului e legat
doar la 127.0.0.1 pe VM, deci numai nginx ajunge la API. Adresa conexiunii (`request.client`) nu
contează când există antetul: uvicorn rulează cu `--proxy-headers`, deci ea vine din
`X-Forwarded-For`. Adresele IPv6 se grupează pe /64 (un client își poate schimba ușor adresa în
rețeaua lui). Pe lângă limita pe adresă există și una globală. IP-ul nu se loghează.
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


def _normalized(raw: str) -> str | None:
    try:
        address = ipaddress.ip_address(raw.strip())
    except ValueError:
        return None
    if isinstance(address, ipaddress.IPv6Address):
        if address.ipv4_mapped is not None:
            return str(address.ipv4_mapped)
        return str(ipaddress.ip_network((address, 64), strict=False))
    return str(address)


def client_key(request: Request) -> str:
    """Cheia clientului: `X-Real-IP` pus de nginx; altfel (rulare locală, fără nginx) adresa
    conexiunii. Adresele IPv6 devin rețeaua lor /64."""
    forwarded = _normalized(request.headers.get("x-real-ip", ""))
    if forwarded is not None:
        return forwarded
    peer = request.client.host if request.client else ""
    return _normalized(peer) or "unknown"


GLOBAL_KEY = "*"


def refuse_if_blocked(limiter: SlidingWindowLimiter, key: str, overall: SlidingWindowLimiter) -> None:
    if limiter.blocked(key) or overall.blocked(GLOBAL_KEY):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, TOO_MANY)


def record(limiter: SlidingWindowLimiter, key: str, overall: SlidingWindowLimiter) -> None:
    limiter.hit(key)
    overall.hit(GLOBAL_KEY)


# 10 coduri greșite în 15 minute de pe aceeași adresă (300 în total); 5 familii noi pe oră (50 în total).
invite_failures = SlidingWindowLimiter(limit=10, window_s=15 * 60)
invite_failures_all = SlidingWindowLimiter(limit=300, window_s=15 * 60)
family_creations = SlidingWindowLimiter(limit=5, window_s=60 * 60)
family_creations_all = SlidingWindowLimiter(limit=50, window_s=60 * 60)
