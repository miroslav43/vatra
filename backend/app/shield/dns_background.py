"""Clasificarea în fundal a domeniilor necunoscute, dar suspecte, cerute prin DNS-ul de familie.

Aceeași funcție ca `POST /shield/classify` (`classify.classify`), cu domeniul și nimic altceva.
Cererea DNS curentă nu așteaptă: trece, iar următoarea respectă verdictul (ca pe telefon).

- cel mult MAX_CONCURRENT clasificări deodată și MAX_PENDING în așteptare; peste atât, cererea
  de clasificare se pierde (doar se numără), iar domeniul se va cere iar la o întrebare viitoare;
- același domeniu nu se pune din nou în coadă mai devreme de REQUEUE_AFTER_S (rezerva fără model nu
  se salvează în bază, deci fără această memorie fiecare întrebare DNS ar porni o clasificare).
"""

from __future__ import annotations

import asyncio
import logging
import time

from app.shield.classify import UNSAVED_TTL_S, classify
from app.shield.names import verdict_key

log = logging.getLogger("vatra.shield.dns")

MAX_CONCURRENT = 4
MAX_PENDING = 64
REQUEUE_AFTER_S = UNSAVED_TTL_S
MAX_RECENT = 5000

_semaphore = asyncio.Semaphore(MAX_CONCURRENT)
_tasks: set[asyncio.Task[None]] = set()
_recent: dict[str, float] = {}  # cheia domeniului → momentul punerii în coadă (time.monotonic)


def _forget_old(now: float) -> None:
    for key in [key for key, queued in _recent.items() if now - queued >= REQUEUE_AFTER_S]:
        _recent.pop(key, None)
    while len(_recent) >= MAX_RECENT:
        _recent.pop(next(iter(_recent)))  # cea mai veche intrare


async def _run(domain: str) -> None:
    async with _semaphore:
        try:
            await classify(domain)
        except Exception as exc:  # noqa: BLE001 - sarcina din fundal nu are cui întoarce eroarea
            log.warning("dns.classify_failed type=%s", type(exc).__name__)


def is_queued(domain: str) -> bool:
    """Domeniul a fost pus în coadă de curând (clasificarea rulează sau abia s-a terminat)."""
    queued = _recent.get(verdict_key(domain))
    return queued is not None and time.monotonic() - queued < REQUEUE_AFTER_S


def schedule(domain: str) -> bool:
    """Pornește clasificarea fără s-o aștepte. False dacă domeniul e deja în coadă sau coada e plină.

    `domain` este deja validat (`dns_decide.worth_classifying`). Se cheamă din bucla de evenimente.
    """
    key = verdict_key(domain)
    now = time.monotonic()
    if key in _recent and now - _recent[key] < REQUEUE_AFTER_S:
        return False
    if len(_tasks) >= MAX_PENDING:
        return False
    _forget_old(now)
    _recent[key] = now
    task = asyncio.create_task(_run(domain))
    _tasks.add(task)
    task.add_done_callback(_tasks.discard)
    return True
