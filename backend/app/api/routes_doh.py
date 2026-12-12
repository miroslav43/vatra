"""DNS-ul de familie: endpoint-ul DoH (RFC 8484), `GET|POST /dns/{token}/dns-query`.

Pașii, separați ca nicio parte să nu afle mai mult decât îi trebuie:
1. tokenul se verifică singur (`dns_tokens.token_key`): greșit sau revocat → 404, iar eșecurile se
   numără pe client (după 10 în 15 minute → 429); un token valid are o limită de volum (1200/minut);
2. cererea DNS se citește strict (`dns_message`): stricată, prea mare sau `dns=` invalid → 400;
3. decizia primește doar etichetele numelui (`dns_decide.decide`); tokenul nu merge mai departe;
4. BLOCK/REFUSE → NXDOMAIN construit de noi; altfel cererea brută pleacă la upstream (SERVFAIL la
   eroare); un nume suspect necunoscut pornește clasificarea în fundal și primește TTL scurt.

Nimic despre cereri nu se scrie în bază. Logul are doar contoare agregate (`dns_stats`); calea cu
tokenul și întrebarea din `?dns=` sunt redactate în logul de acces (`main.py` și nginx).
"""

from __future__ import annotations

import base64
import binascii
import logging
import re
import time

from fastapi import APIRouter, HTTPException, Request, Response, status
from fastapi.concurrency import run_in_threadpool
from sqlalchemy.exc import SQLAlchemyError

from app.api.dns_tokens import token_key
from app.api.ratelimit import ClientLimit, SlidingWindowLimiter, client_keys
from app.shield import dns_background
from app.shield.dns_decide import DnsAction, decide
from app.shield.dns_message import DnsFormatError, DnsQuery, clamp_ttl, host_name, nxdomain, parse_query, servfail
from app.shield.dns_stats import Outcome, stats
from app.shield.dns_upstream import UpstreamError, resolve
from app.shield.safe_search import safe_addresses, safe_response

router = APIRouter(tags=["dns"])
log = logging.getLogger("vatra.shield.dns")

DNS_MESSAGE = "application/dns-message"
MAX_QUERY_BYTES = 4096
MAX_PARAM_CHARS = (MAX_QUERY_BYTES * 4 + 2) // 3  # base64url fără completare
PENDING_TTL_S = 5  # ca PENDING_TTL_SECONDS de pe telefon
_BASE64URL = re.compile(r"[A-Za-z0-9_-]+={0,2}")
_NOT_FOUND = "Adresa DNS nu există sau a fost oprită."
_BAD_QUERY = "Cererea DNS nu este validă."
_BAD_TYPE = "Cererea DNS trebuie trimisă ca application/dns-message."
_TOO_MANY = "Prea multe cereri. Încearcă din nou peste câteva minute."

# 10 tokenuri greșite în 15 minute pe adresă (30 pe o alocare IPv6 /48), ca la codurile de invitație.
token_failures = ClientLimit(
    SlidingWindowLimiter(limit=10, window_s=15 * 60), SlidingWindowLimiter(limit=30, window_s=15 * 60)
)
# Un browser obișnuit face câteva zeci de cereri pe minut; peste atât, pe același token → 429.
token_volume = SlidingWindowLimiter(limit=1200, window_s=60)
# Clasificări noi pornite de un singur token: un token nu poate ocupa singur coada comună.
token_classifications = SlidingWindowLimiter(limit=30, window_s=10 * 60)


def _refuse(code: int, detail: str, outcome: Outcome) -> HTTPException:
    stats.record(outcome)
    return HTTPException(status_code=code, detail=detail)


async def _authorize(token: str, request: Request) -> str:
    """Tokenul valid trece (în limita de volum); unul greșit se numără pe client.

    Un token valid nu e oprit de eșecurile altora de pe aceeași adresă: un browser uitat cu o adresă
    veche (revocată) nu blochează celelalte dispozitive din aceeași rețea Wi-Fi. Tokenul are 256 de
    biți, deci limita nu apără o ghicire (imposibilă), ci serverul de cereri inutile.
    """
    key = await run_in_threadpool(token_key, token)
    if key is None:
        keys = client_keys(request)
        try:
            token_failures.refuse_if_blocked(keys)
        except HTTPException:
            raise _refuse(status.HTTP_429_TOO_MANY_REQUESTS, _TOO_MANY, Outcome.CLIENT_LIMITED) from None
        token_failures.record(keys)
        raise _refuse(status.HTTP_404_NOT_FOUND, _NOT_FOUND, Outcome.TOKEN_INVALID)
    if token_volume.blocked(key):
        raise _refuse(status.HTTP_429_TOO_MANY_REQUESTS, _TOO_MANY, Outcome.TOKEN_LIMITED)
    token_volume.hit(key)
    return key


def _decode_param(value: str | None) -> bytes:
    if not value or len(value) > MAX_PARAM_CHARS or _BASE64URL.fullmatch(value) is None:
        raise _refuse(status.HTTP_400_BAD_REQUEST, _BAD_QUERY, Outcome.BAD_REQUEST)
    data = value.rstrip("=")
    try:
        return base64.urlsafe_b64decode(data + "=" * (-len(data) % 4))
    except (binascii.Error, ValueError):
        raise _refuse(status.HTTP_400_BAD_REQUEST, _BAD_QUERY, Outcome.BAD_REQUEST) from None


async def _read_body(request: Request) -> bytes:
    """Corpul, cel mult MAX_QUERY_BYTES; citirea se oprește imediat ce trece de limită."""
    media_type = request.headers.get("content-type", "").split(";")[0].strip().lower()
    if media_type != DNS_MESSAGE:
        raise _refuse(status.HTTP_415_UNSUPPORTED_MEDIA_TYPE, _BAD_TYPE, Outcome.BAD_REQUEST)
    declared = request.headers.get("content-length", "")
    if declared.isdigit() and int(declared) > MAX_QUERY_BYTES:
        raise _refuse(status.HTTP_400_BAD_REQUEST, _BAD_QUERY, Outcome.BAD_REQUEST)
    body = bytearray()
    async for chunk in request.stream():
        body.extend(chunk)
        if len(body) > MAX_QUERY_BYTES:
            raise _refuse(status.HTTP_400_BAD_REQUEST, _BAD_QUERY, Outcome.BAD_REQUEST)
    return bytes(body)


def _dns_response(message: bytes, started: float, outcome: Outcome) -> Response:
    stats.record(outcome, (time.perf_counter() - started) * 1000)
    return Response(content=message, media_type=DNS_MESSAGE, headers={"Cache-Control": "no-store"})


def _schedule_classification(query: DnsQuery, key: str) -> bool:
    """True dacă numele e (sau era deja) în coadă; False dacă nu mai e loc (pe token sau în total).

    Un nume suspect necunoscut care nu se poate clasifica nu trece: primește SERVFAIL (temporar),
    ca o coadă plină să nu devină o cale de ocolire a scutului.
    """
    name = ".".join(query.labels)  # decide a întors CLASSIFY, deci numele e valid
    if dns_background.is_queued(name):
        stats.record(Outcome.CLASSIFY_SKIPPED)
        return True
    if token_classifications.blocked(key):
        stats.record(Outcome.CLASSIFY_SKIPPED)
        return False
    queued = dns_background.schedule(name)
    if queued:
        token_classifications.hit(key)
    stats.record(Outcome.CLASSIFY_QUEUED if queued else Outcome.CLASSIFY_SKIPPED)
    return queued


async def _answer(message: bytes, started: float, key: str) -> Response:
    try:
        query = parse_query(message)
    except DnsFormatError:
        raise _refuse(status.HTTP_400_BAD_REQUEST, _BAD_QUERY, Outcome.BAD_REQUEST) from None
    try:
        action = await run_in_threadpool(decide, query.labels)
    except SQLAlchemyError as exc:
        log.warning("dns.decide_failed type=%s", type(exc).__name__)
        return _dns_response(servfail(query), started, Outcome.SERVFAIL)
    if action in (DnsAction.BLOCK, DnsAction.REFUSE):
        outcome = Outcome.BLOCKED if action == DnsAction.BLOCK else Outcome.REFUSED
        return _dns_response(nxdomain(query), started, outcome)
    name = host_name(query.labels)
    safe = safe_addresses(name) if name is not None else None
    if safe is not None:   # Google: căutarea sigură (safe_search.py), fără upstream
        return _dns_response(safe_response(query, safe), started, Outcome.SAFE_SEARCH)
    pending = action == DnsAction.CLASSIFY
    if pending and not _schedule_classification(query, key):
        return _dns_response(servfail(query), started, Outcome.SERVFAIL)
    try:
        answer = await resolve(query.message)
    except UpstreamError:
        return _dns_response(servfail(query), started, Outcome.SERVFAIL)
    if pending:
        return _dns_response(clamp_ttl(answer, PENDING_TTL_S), started, Outcome.PENDING)
    return _dns_response(answer, started, Outcome.FORWARDED)


@router.get("/dns/{token}/dns-query")
async def doh_get(token: str, request: Request, dns: str | None = None) -> Response:
    started = time.perf_counter()
    key = await _authorize(token, request)
    return await _answer(_decode_param(dns), started, key)


@router.post("/dns/{token}/dns-query")
async def doh_post(token: str, request: Request) -> Response:
    started = time.perf_counter()
    key = await _authorize(token, request)
    return await _answer(await _read_body(request), started, key)
