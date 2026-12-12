"""Contoarele DNS-ului de familie: o singură linie agregată în log, cel mult o dată pe minut.

Fără domenii, tokenuri, membri sau adrese: doar câte cereri au avut fiecare rezultat și durata
(medie și maximă) a celor la care am răspuns cu un mesaj DNS. Linia apare doar când există trafic.
"""

from __future__ import annotations

import logging
import threading
import time
from collections import Counter
from enum import Enum

log = logging.getLogger("vatra.shield.dns")

STATS_INTERVAL_S = 60.0


class Outcome(Enum):
    BLOCKED = "blocked"  # NXDOMAIN după un verdict care blochează
    REFUSED = "refused"  # NXDOMAIN pentru un nume care nu e nume de gazdă
    FORWARDED = "forwarded"  # răspunsul upstream
    SAFE_SEARCH = "safe_search"  # Google: căutarea sigură, fără upstream
    PENDING = "pending"  # răspunsul upstream cu TTL scurt, domeniu la clasificare
    SERVFAIL = "servfail"  # upstream-ul sau baza nu au răspuns
    BAD_REQUEST = "bad_request"  # 400/415: cerere DNS stricată sau prea mare
    TOKEN_INVALID = "token_invalid"  # 404
    CLIENT_LIMITED = "client_limited"  # 429 după prea multe tokenuri greșite
    TOKEN_LIMITED = "token_limited"  # 429 peste volumul unui token valid
    CLASSIFY_QUEUED = "classify_queued"
    CLASSIFY_SKIPPED = "classify_skipped"  # deja în coadă sau coada plină


class DnsStats:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._counts: Counter[Outcome] = Counter()
        self._answered = 0
        self._total_ms = 0.0
        self._max_ms = 0.0
        self._started = time.monotonic()

    def record(self, outcome: Outcome, ms: float | None = None) -> None:
        with self._lock:
            self._counts[outcome] += 1
            if ms is not None:
                self._answered += 1
                self._total_ms += ms
                self._max_ms = max(self._max_ms, ms)
            now = time.monotonic()
            if now - self._started >= STATS_INTERVAL_S:
                self._flush(now)

    def _flush(self, now: float) -> None:
        counts = " ".join(f"{item.value}={self._counts[item]}" for item in Outcome)
        average = self._total_ms / self._answered if self._answered else 0.0
        log.info(
            "dns.stats s=%d %s avg_ms=%d max_ms=%d", now - self._started, counts, average, self._max_ms
        )
        self._counts = Counter()
        self._answered = 0
        self._total_ms = 0.0
        self._max_ms = 0.0
        self._started = now


stats = DnsStats()
