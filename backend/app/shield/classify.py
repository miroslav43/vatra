"""Clasificarea unui domeniu cerut de telefonul minorului (`POST /shield/classify`).

1. Verdict neexpirat în `domain_verdicts` (listă, AI sau om) → răspuns imediat.
2. Altfel un asyncio.Lock pe domeniu (în proces): a doua cerere simultană așteaptă și
   primește verdictul primei, deci pagina se deschide o singură dată (punctul 9).
3. Pagina (fetch cu protecție SSRF); dacă redirecționează spre un domeniu blocat de o
   regulă, verdictul vine din acea regulă, fără model.
4. Agentul Conținut; acțiunea o alege `policy.decide`. Verdictul modelului se salvează
   AI_VERDICT_DAYS (30 de zile); un WARN pune domeniul și în coada de verificare.
5. Rezerva (fără pagină, fără model) nu se salvează în bază: rămâne 10 minute în memorie,
   ca cererile repetate să nu redeschidă pagina, iar domeniul să fie reclasificat curând.

Funcția nu primește și nu știe cine a întrebat. Logul are doar eticheta domeniului (hash),
calea, acțiunea, sursa și durata.
"""

from __future__ import annotations

import asyncio
import logging
import time
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass

from fastapi.concurrency import run_in_threadpool

from app.contracts import Category, ClassifyResponse, ShieldAction, VerdictSource
from app.db import session_scope
from app.shield import policy
from app.shield.appeals import queue_auto_review
from app.shield.content_agent import assess
from app.shield.fetch import fetch_page
from app.shield.names import log_tag, verdict_key
from app.shield.verdicts import StoredVerdict, find_blocking, find_verdict, save_ai_verdict

log = logging.getLogger("vatra.shield.classify")

UNSAVED_TTL_S = 600.0  # cât ține în memorie un rezultat care nu vine de la model
UNSAVED_MAX_ENTRIES = 5000


@dataclass(frozen=True)
class _Remembered:
    verdict: policy.Verdict
    expires_at: float  # time.monotonic()


# Starea din proces (un singur worker uvicorn): lock-urile pe domeniu și rezervele recente.
_locks: dict[str, asyncio.Lock] = {}
_lock_users: dict[str, int] = {}
_unsaved: dict[str, _Remembered] = {}


@asynccontextmanager
async def _domain_lock(key: str) -> AsyncIterator[None]:
    """Un lock pe domeniu, șters când nu-l mai folosește nimeni (dicționarul nu crește)."""
    lock = _locks.setdefault(key, asyncio.Lock())
    _lock_users[key] = _lock_users.get(key, 0) + 1
    try:
        async with lock:
            yield
    finally:
        remaining = _lock_users[key] - 1
        if remaining:
            _lock_users[key] = remaining
        else:
            _lock_users.pop(key, None)
            _locks.pop(key, None)


def _remembered(key: str) -> policy.Verdict | None:
    item = _unsaved.get(key)
    if item is None:
        return None
    if item.expires_at <= time.monotonic():
        _unsaved.pop(key, None)
        return None
    return item.verdict


def _remember(key: str, result: policy.Verdict) -> None:
    now = time.monotonic()
    if len(_unsaved) >= UNSAVED_MAX_ENTRIES:
        for stale in [name for name, item in _unsaved.items() if item.expires_at <= now]:
            _unsaved.pop(stale, None)
        if len(_unsaved) >= UNSAVED_MAX_ENTRIES:
            _unsaved.pop(next(iter(_unsaved)))  # cel mai vechi
    _unsaved[key] = _Remembered(result, now + UNSAVED_TTL_S)


def _lookup(key: str) -> StoredVerdict | None:
    with session_scope() as db:
        return find_verdict(db, key)


def _blocking_in_chain(chain: tuple[str, ...]) -> StoredVerdict | None:
    with session_scope() as db:
        return find_blocking(db, tuple(verdict_key(domain) for domain in chain))


def _save(key: str, category: Category, confidence: float, queue_review: bool) -> None:
    with session_scope() as db:
        save_ai_verdict(db, key, category, confidence)
        if queue_review:
            queue_auto_review(db, key)


async def _known(key: str) -> tuple[policy.Verdict, str] | None:
    """Baza întâi (o listă bate orice), apoi rezervele recente din memorie."""
    stored = await run_in_threadpool(_lookup, key)
    if stored is not None:
        path = "list" if stored.source == VerdictSource.LIST else "db"
        return stored.to_verdict(), path
    remembered = _remembered(key)
    if remembered is not None:
        return remembered, "memory"
    return None


async def _classify_new(key: str, domain: str) -> tuple[policy.Verdict, str]:
    page = await fetch_page(domain)
    if page is not None and page.redirects:
        target = await run_in_threadpool(_blocking_in_chain, page.redirects)
        if target is not None:
            # Regula: domeniul trimite spre unul blocat deja, deci primește verdictul lui.
            result = policy.verdict(target.category, target.confidence, VerdictSource.AI)
            await run_in_threadpool(_save, key, target.category, target.confidence, False)
            return result, "redirect"
    content = await assess(page)
    if not content.from_model:
        result = policy.default_verdict()
        _remember(key, result)
        return result, "fallback"
    result = policy.verdict(content.category, content.confidence, VerdictSource.AI)
    queue_review = result.action == ShieldAction.WARN
    await run_in_threadpool(_save, key, content.category, content.confidence, queue_review)
    return result, "model"


async def classify(domain: str) -> ClassifyResponse:
    """Verdictul pentru domeniu; `domain` este deja validat (DOMAIN_PATTERN, lungime)."""
    started = time.perf_counter()
    key = verdict_key(domain)
    found = await _known(key)
    if found is None:
        async with _domain_lock(key):
            found = await _known(key)  # a doua cerere primește aici verdictul primei
            if found is None:
                found = await _classify_new(key, domain)
    result, path = found
    log.info(
        "shield.classify dom=%s path=%s action=%s source=%s ms=%d",
        log_tag(key),
        path,
        result.action.value,
        result.source.value if result.source is not None else "none",
        (time.perf_counter() - started) * 1000,
    )
    return policy.to_response(domain, result)
