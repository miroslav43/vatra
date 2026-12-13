"""„Verifică un mesaj”, fără cont: pagina publică `/v1/try/` și `POST /v1/try/check`.

Pentru oricine vrea să încerce Vatra pe loc (de exemplu un jurat), fără aplicație: lipește un SMS sau un mesaj și
primește același verdict ca F2 pe telefon (`companions.pipeline.check_message`), cu aceleași praguri și reguli.
- Nu se salvează nimic în bază și nu pleacă nimic spre vreo familie: nu există om, poartă sau semnal. Ca orice
  verificare, rezultatul (cu citatele din mesaj) stă în memoria procesului cel mult MEMORY_TTL_S (10 minute).
- Logul are doar riscul și durata, niciodată textul (ca restul API-ului).
- 10 verificări la 10 minute pe adresă și 300 pe oră în total (`ratelimit.public_checks`): modelul nu poate fi
  folosit pe bani străini. Peste limită: 429 cu un text de citit.
- `PUBLIC_TRY=false` oprește pagina și ruta (404), fără alt efect.
"""

from __future__ import annotations

import logging
import time

from fastapi import APIRouter, HTTPException, Request, status
from fastapi.responses import RedirectResponse, Response

from app.api.ratelimit import client_keys, public_checks, public_checks_total
from app.api.routes_web import SECURITY_HEADERS, WEB_DIR, _load_files
from app.companions.pipeline import check_message
from app.config import settings
from app.contracts import CheckRequest, CheckResponse

log = logging.getLogger("vatra.try")

router = APIRouter(tags=["try"])
page_router = APIRouter(tags=["try"], include_in_schema=False)

# Toate cererile publice împart același „om”: memoria de 10 minute a verificărilor nu leagă textul de cineva.
PUBLIC_SUBJECT = "public-try"
PAGE_DIR = WEB_DIR / "try"
PAGE_INDEX = "index.html"
PAGE_FILES = (PAGE_INDEX, "try.css", "try.js")
# Focul (`web/hearth.js`) își ia imaginile față de pagină: le servim și de aici.
HEARTH_FILES = ("vatra-lit.webp", "vatra-mask.webp")
_PAGE = {**_load_files(PAGE_DIR, PAGE_FILES), **_load_files(WEB_DIR, HEARTH_FILES)}

_OFF = "Pagina aceasta nu e pornită."
_TOO_MANY = "Ai verificat multe mesaje în ultimele minute. Mai încearcă puțin mai târziu."
_BUSY = "Sunt multe verificări acum. Mai încearcă peste câteva minute."
_UNAVAILABLE = "Verificarea nu merge acum. Mai încearcă puțin mai târziu."


def _require_on() -> None:
    if not settings.public_try:
        raise HTTPException(status.HTTP_404_NOT_FOUND, _OFF)


@router.post("/try/check", response_model=CheckResponse)
async def try_check(body: CheckRequest, request: Request) -> CheckResponse:
    _require_on()
    keys = client_keys(request)
    try:
        public_checks.refuse_if_blocked(keys)
    except HTTPException:
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, _TOO_MANY) from None
    if public_checks_total.blocked("all"):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, _BUSY)
    public_checks.record(keys)
    public_checks_total.hit("all")
    started = time.monotonic()
    try:
        result = await check_message(subject_id=PUBLIC_SUBJECT, text=body.text, sender=body.sender)
    except ValueError as exc:  # mesajele noastre, fără textul primit
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)) from exc
    except Exception as exc:  # noqa: BLE001 - orice altă eroare: 503, fără text în log
        log.error("try.failed error=%s", type(exc).__name__)
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, _UNAVAILABLE) from exc
    log.info("try.checked risk=%s ms=%d", result.risk.value, (time.monotonic() - started) * 1000)
    return result


def _serve(name: str) -> Response:
    page_file = _PAGE.get(name)
    if not settings.public_try or page_file is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, _OFF, headers=dict(SECURITY_HEADERS))
    return Response(
        content=page_file.body,
        media_type=page_file.media_type,
        headers={**SECURITY_HEADERS, "Cache-Control": page_file.cache_control},
    )


@page_router.api_route("/try", methods=["GET", "HEAD"])
def try_without_slash() -> RedirectResponse:
    return RedirectResponse(url="try/", status_code=status.HTTP_308_PERMANENT_REDIRECT)


@page_router.api_route("/try/", methods=["GET", "HEAD"])
def try_index() -> Response:
    return _serve(PAGE_INDEX)


@page_router.api_route("/try/{name}", methods=["GET", "HEAD"])
def try_file(name: str) -> Response:
    return _serve(name)


router.include_router(page_router)
