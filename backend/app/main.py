"""Aplicația FastAPI: toate routerele sub /v1, `GET /v1/health`.

Pornire: `uvicorn app.main:app`. La pornire verifică variabilele de mediu și creează tabelele.
Pagina web pentru omul de sprijin stă sub `/v1/web/` (`api/routes_web.py`, fișierele în `app/web/`).
Recenzia contestațiilor: `/v1/review/*` și pagina `/v1/review/` (`api/routes_review.py`, REVIEW_TOKEN).
Logurile conțin doar identificatori și durate, niciodată text, transcrieri sau domenii.
"""

from __future__ import annotations

import asyncio
import logging
import re
import time
import traceback
from collections.abc import AsyncIterator, Awaitable, Callable
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request, Response, status
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app.api import (
    routes_account,
    routes_availability,
    routes_companion,
    routes_dns_token,
    routes_doh,
    routes_family,
    routes_family_manage,
    routes_help,
    routes_incidents,
    routes_journal_export,
    routes_kid_account,
    routes_kid_agent,
    routes_kid_phone,
    routes_kid_profile,
    routes_kids,
    routes_me,
    routes_me_kid,
    routes_pair,
    routes_plans,
    routes_review,
    routes_shield,
    routes_signals,
    routes_suggestion,
    routes_try,
    routes_web,
)
from app.config import settings
from app.contracts import HealthResponse
from app.db import init_db
from app.stt.client import warm_up

API_PREFIX = "/v1"
LOG_FORMAT = "%(asctime)s %(levelname)s %(name)s %(message)s"
# httpx loghează URL-urile cerute la INFO (ar scăpa domeniile din scut): le ridicăm la WARNING.
_QUIET_LOGGERS = ("httpx", "httpcore")
_BAD_REQUEST = "Ceva din ce ai scris lipsește sau nu are forma bună. Verifică și încearcă din nou."
_SERVER_ERROR = "A apărut o eroare pe server. Încearcă din nou peste câteva secunde."

logging.basicConfig(level=logging.INFO, format=LOG_FORMAT)
for _name in _QUIET_LOGGERS:
    logging.getLogger(_name).setLevel(logging.WARNING)
log = logging.getLogger("vatra.api")

# Codul de invitație stă în cale (/v1/invites/{code}/accept): nu ajunge în logul de acces.
_INVITE_PATH = re.compile(r"(/invites/)[^/?\s]+")
# DNS-ul de familie: tokenul stă în cale, iar întrebarea (deci domeniul) în `?dns=`; rămâne doar ruta.
_DNS_PATH = re.compile(r"(/v1/dns/)\S*")
# Linkul de dezinstalare al extensiei poartă o cheie în `?d=`.
_REMOVED_PATH = re.compile(r"(/v1/kid-ext/removed)\S*")


def _redact(value: str) -> str:
    value = _REMOVED_PATH.sub(r"\1?***", value)
    return _INVITE_PATH.sub(r"\1***", _DNS_PATH.sub(r"\1***/dns-query", value))


class _RedactInviteCodes(logging.Filter):
    def filter(self, record: logging.LogRecord) -> bool:
        if isinstance(record.args, tuple):
            record.args = tuple(
                _redact(arg) if isinstance(arg, str) else arg for arg in record.args
            )
        return True


logging.getLogger("uvicorn.access").addFilter(_RedactInviteCodes())


def _route_template(request: Request) -> str:
    """Șablonul rutei (/v1/invites/{code}/accept), nu calea cu valorile din ea."""
    route = request.scope.get("route")
    return getattr(route, "path", "<nepotrivită>")


@asynccontextmanager
async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
    settings.require_api()
    started = time.monotonic()
    init_db()
    init_db_ms = (time.monotonic() - started) * 1000
    # whisper_local: modelul se încarcă înainte de primul apel (blochează doar pornirea)
    await asyncio.to_thread(warm_up)
    log.info(
        "api.started init_db_ms=%d llm_enabled=%s stt_provider=%s",
        init_db_ms,
        settings.llm_enabled,
        settings.stt_provider,
    )
    yield
    log.info("api.stopped")


app = FastAPI(
    title="Vatra API",
    version="0.1.0",
    lifespan=lifespan,
    docs_url=f"{API_PREFIX}/docs",
    redoc_url=None,
    openapi_url=f"{API_PREFIX}/openapi.json",
)

for _module in (
    routes_account,      # conturile: intrarea, parola, dispozitivele mele
    routes_family,
    routes_family_manage,  # invitațiile trimise, numele și rolul meu, ieșirea din familie
    routes_help,
    routes_incidents,
    routes_me,
    routes_availability,
    routes_journal_export,
    routes_companion,
    routes_shield,
    routes_signals,     # coloana „Țintă”: ALL_GOOD de pe telefon, cardurile PROPOSAL / ALL_GOOD
    routes_suggestion,  # coloana „Țintă”: agentul Legătură (doar /me/)
    routes_web,
    routes_try,          # „Verifică un mesaj” fără cont: pagina publică /v1/try/
    routes_plans,
    routes_dns_token,
    routes_doh,
    routes_review,
    routes_pair,         # zona copilului: codul de pe TV sau din extensie
    routes_kid_account,  # zona copilului: contul lui, propunerea de tutore, ieșirea cu PIN
    routes_kid_agent,    # zona copilului: agentul, cele două profiluri, jurnalul
    routes_kid_phone,    # zona copilului: aplicațiile și mesajele de pe telefonul copilului
    routes_kid_profile,  # zona copilului: profilul, propunerea de treaptă
    routes_kids,         # zona copilului: tutorele
    routes_me_kid,       # zona copilului: TV, extensie, telefonul copilului
):
    app.include_router(_module.router, prefix=API_PREFIX)


@app.exception_handler(RequestValidationError)
async def explain_bad_request(_request: Request, exc: RequestValidationError) -> JSONResponse:
    """Un 422 pe care omul îl poate citi. `fields` spune unde e greșeala, fără valoarea trimisă (poate fi o parolă)."""
    fields = [".".join(str(part) for part in error["loc"]) for error in exc.errors()]
    return JSONResponse(
        status_code=status.HTTP_422_UNPROCESSABLE_CONTENT, content={"detail": _BAD_REQUEST, "fields": fields}
    )


@app.middleware("http")
async def hide_unhandled_errors(
    request: Request, call_next: Callable[[Request], Awaitable[Response]]
) -> Response:
    """O eroare neprinsă: în log doar ruta, tipul și cadrele, fără mesajul ei (poate conține date)."""
    try:
        return await call_next(request)
    except Exception as exc:  # noqa: BLE001 - granița procesului HTTP
        log.error(
            "api.unhandled_error method=%s path=%s type=%s\n%s",
            request.method,
            _route_template(request),
            type(exc).__name__,
            "".join(traceback.format_tb(exc.__traceback__)),
        )
        return JSONResponse(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, content={"detail": _SERVER_ERROR}
        )


@app.get(f"{API_PREFIX}/health", response_model=HealthResponse, tags=["health"])
def health() -> HealthResponse:
    return HealthResponse()
