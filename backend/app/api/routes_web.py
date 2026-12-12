"""Pagina web pentru omul de sprijin: fișiere statice sub `/v1/web/`.

Se servesc doar fișierele din `WEB_FILES`, citite o dată la pornire din `app/web/`; numele din
cale nu ajunge niciodată pe disc. Fiecare răspuns are antete stricte (CSP doar 'self', nosniff,
fără Referer), iar `index.html` nu se păstrează în cache. Pagina folosește rutele existente
(`/account/login`, `/invites/{code}/accept`, `/inbox`, `/incidents/...`); nu știe numere de telefon și nu are alt
conținut decât ce primește aplicația omului de sprijin.
"""

from __future__ import annotations

import logging
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
from types import MappingProxyType

from fastapi import APIRouter, HTTPException, status
from fastapi.responses import RedirectResponse, Response

log = logging.getLogger(__name__)

router = APIRouter(tags=["web"], include_in_schema=False)

WEB_DIR = Path(__file__).resolve().parent.parent / "web"
INDEX = "index.html"
WEB_FILES = (
    INDEX,
    "app.css",
    "app.js",
    "api.js",
    "availability.js",
    "device.js",
    "dom.js",
    "inbox.js",
    "login.js",
    "model.js",
    "plans.js",
    "poll.js",
    "request.js",
    "texts.js",
    "hearth.js",
    "favicon.svg",
    "inter.woff2",
    "vatra-lit.webp",
    "vatra-mask.webp",
)

_MEDIA_TYPES = MappingProxyType(
    {
        ".html": "text/html; charset=utf-8",
        ".css": "text/css; charset=utf-8",
        ".js": "text/javascript; charset=utf-8",
        ".svg": "image/svg+xml",
        ".webp": "image/webp",
        ".woff2": "font/woff2",
    }
)
_CACHE_INDEX = "no-store"
# Modulele și stilul se revalidează la fiecare încărcare: o versiune nouă ajunge imediat.
_CACHE_ASSET = "no-cache"

CONTENT_SECURITY_POLICY = "; ".join(
    (
        "default-src 'self'",
        "script-src 'self'",
        "style-src 'self'",
        "connect-src 'self'",
        "frame-ancestors 'none'",
        "base-uri 'none'",
        "form-action 'self'",
    )
)
SECURITY_HEADERS: Mapping[str, str] = MappingProxyType(
    {
        "Content-Security-Policy": CONTENT_SECURITY_POLICY,
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "no-referrer",
    }
)
_NOT_FOUND = "Fișierul nu există."


@dataclass(frozen=True)
class WebFile:
    body: bytes
    media_type: str
    cache_control: str


def _load_files(directory: Path, names: tuple[str, ...]) -> Mapping[str, WebFile]:
    """Citește fișierele paginii; unul lipsă se loghează și răspunde 404, fără să oprească API-ul."""
    files: dict[str, WebFile] = {}
    for name in names:
        path = directory / name
        try:
            body = path.read_bytes()
        except OSError as exc:
            log.error("web.file_missing name=%s type=%s", name, type(exc).__name__)
            continue
        files[name] = WebFile(
            body=body,
            media_type=_MEDIA_TYPES[path.suffix],
            cache_control=_CACHE_INDEX if name == INDEX else _CACHE_ASSET,
        )
    return MappingProxyType(files)


_FILES = _load_files(WEB_DIR, WEB_FILES)


def _serve(name: str) -> Response:
    web_file = _FILES.get(name)
    if web_file is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, _NOT_FOUND, headers=dict(SECURITY_HEADERS))
    return Response(
        content=web_file.body,
        media_type=web_file.media_type,
        headers={**SECURITY_HEADERS, "Cache-Control": web_file.cache_control},
    )


@router.api_route("/web", methods=["GET", "HEAD"])
def web_without_slash() -> RedirectResponse:
    """`/v1/web` → `/v1/web/` (relativ, ca să meargă și în spatele proxy-ului)."""
    return RedirectResponse(url="web/", status_code=status.HTTP_308_PERMANENT_REDIRECT)


@router.api_route("/web/", methods=["GET", "HEAD"])
def web_index() -> Response:
    return _serve(INDEX)


@router.api_route("/web/{name}", methods=["GET", "HEAD"])
def web_file(name: str) -> Response:
    return _serve(name)
