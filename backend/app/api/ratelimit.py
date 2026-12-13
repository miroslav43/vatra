"""Limite simple de încercări, în memoria procesului (API-ul rulează într-un singur proces).

Folosite pe rutele fără token: `POST /invites/{code}/accept` (încercările greșite, ca un cod
să nu poată fi ghicit) și `POST /families` (crearea de familii în masă). Cheia e adresa IP a
clientului, din `X-Real-IP`: nginx îl SUPRASCRIE cu `$remote_addr`, iar portul API-ului e legat
doar la 127.0.0.1 pe VM, deci numai nginx ajunge la API. Adresa conexiunii (`request.client`) nu
contează când există antetul: uvicorn rulează cu `--proxy-headers`, deci ea vine din
`X-Forwarded-For`. Adresele IPv6 se numără pe /64 și pe /48 (un client își poate schimba ușor
adresa în alocarea lui). Nu există blocare globală. IP-ul nu se loghează.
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

    def forget(self, key: str) -> None:
        with self._lock:
            self._hits.pop(key, None)

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()


def _address(raw: str) -> ipaddress.IPv4Address | ipaddress.IPv6Address | None:
    try:
        address = ipaddress.ip_address(raw.strip())
    except ValueError:
        return None
    if isinstance(address, ipaddress.IPv6Address) and address.ipv4_mapped is not None:
        return address.ipv4_mapped
    return address


@dataclass(frozen=True)
class ClientKeys:
    """`narrow`: adresa IPv4 sau rețeaua IPv6 /64; `wide`: rețeaua IPv6 /48 (o alocare întreagă),
    ca un client să nu-și poată face chei noi la nesfârșit din aceeași alocare. IPv4: doar narrow."""

    narrow: str
    wide: str | None = None


def client_keys(request: Request) -> ClientKeys:
    """Din `X-Real-IP` pus de nginx; altfel (rulare locală, fără nginx) adresa conexiunii."""
    address = _address(request.headers.get("x-real-ip", ""))
    if address is None:
        address = _address(request.client.host if request.client else "")
    if address is None:
        return ClientKeys("unknown")
    if isinstance(address, ipaddress.IPv6Address):
        return ClientKeys(
            str(ipaddress.ip_network((address, 64), strict=False)),
            str(ipaddress.ip_network((address, 48), strict=False)),
        )
    return ClientKeys(str(address))


@dataclass(frozen=True)
class ClientLimit:
    """O limită pe client, verificată pe ambele chei (narrow și, la IPv6, wide)."""

    narrow: SlidingWindowLimiter
    wide: SlidingWindowLimiter

    def refuse_if_blocked(self, keys: ClientKeys) -> None:
        if self.narrow.blocked(keys.narrow) or (keys.wide and self.wide.blocked(keys.wide)):
            raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, TOO_MANY)

    def record(self, keys: ClientKeys) -> None:
        self.narrow.hit(keys.narrow)
        if keys.wide:
            self.wide.hit(keys.wide)


# Fără limită globală care să blocheze pe toată lumea (un atacator ar putea bloca familiile reale):
# codurile aleatoare au 10 caractere, iar limita pe client oprește încercările dintr-un loc.
# 10 coduri greșite în 15 minute pe adresă (30 pe o alocare IPv6 /48); 5 familii noi pe oră (15).
# Pagina publică „Verifică un mesaj” (/v1/try/): 10 verificări în 10 minute pe adresă (30 pe /48) și cel mult
# 300 pe oră în total, ca modelul să nu poată fi folosit pe bani străini. Limita totală oprește doar pagina asta.
public_checks = ClientLimit(
    SlidingWindowLimiter(limit=10, window_s=10 * 60), SlidingWindowLimiter(limit=30, window_s=10 * 60)
)
public_checks_total = SlidingWindowLimiter(limit=300, window_s=60 * 60)

invite_failures = ClientLimit(
    SlidingWindowLimiter(limit=10, window_s=15 * 60), SlidingWindowLimiter(limit=30, window_s=15 * 60)
)
family_creations = ClientLimit(
    SlidingWindowLimiter(limit=5, window_s=60 * 60), SlidingWindowLimiter(limit=15, window_s=60 * 60)
)
# Peste atâtea familii noi pe oră, în total, doar se scrie un avertisment în log (fără blocare).
family_creations_alert = SlidingWindowLimiter(limit=50, window_s=60 * 60)
