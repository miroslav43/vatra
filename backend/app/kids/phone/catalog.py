"""Ce scrie despre o aplicație pe pagina ei publică din Google Play: felul, vârsta PEGI, descrierea, cumpărăturile.

Se cere doar pagina, cu numele pachetului: Google nu află al cui e telefonul. Datele stau în `app_items` și se iau din nou
după 30 de zile. O eroare de rețea nu salvează nimic: „nu știm” nu are voie să arate ca „nu are pagină”. Pagina e scrisă
de altcineva, deci tot ce iese de aici e doar DATE. Nu importă `youtube.py`, care ia de aici numele aplicațiilor.
"""

from __future__ import annotations

import html
import json
import logging
import re
import time
from collections.abc import Collection
from dataclasses import asdict, dataclass
from datetime import datetime, timedelta
from typing import Any

import httpx
from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.contracts_kids import ItemOut, TargetKind
from app.contracts_phone import AppCategory
from app.db import session_scope
from app.db_phone import APP_TITLE_LENGTH, PACKAGE_LENGTH, AppItem, KidApp
from app.kids.youtube_api import TtlCache

log = logging.getLogger("vatra.kids.phone")

REFRESH_AFTER = timedelta(days=30)
ADULT_PEGI = 18
MUSIC = "MUSIC_AND_AUDIO"
_PAGE = "https://play.google.com/store/apps/details"
_IMAGES = "https://play-lh.googleusercontent.com/"
_TIMEOUT_S = 5.0
_TOTAL_S = 8.0                   # toată pagina, și când vine încet
_MAX_BYTES = 4_000_000           # paginile au 1,2-1,4 MB
_DESCRIPTION_MAX = 1000
_IMAGE_MAX = 500

_PACKAGE = re.compile(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+")
_JSON_LD = re.compile(r'<script type="application/ld\+json"[^>]*>(.*?)</script>', re.DOTALL)
_LONG_TEXT = re.compile(r'data-g-id="description"[^>]*>(.*?)</div>', re.DOTALL)
_PURCHASES = re.compile(r">\s*Achiziții în aplic[^<]*<")      # pe pagină scrie prescurtat: „Achiziții în aplic.”
_ADS = re.compile(r">\s*Conține anunțuri\s*<")
_PEGI = re.compile(r"PEGI\s*(3|7|12|16|18)\b")
_TAG = re.compile(r"<[^>]*>")

_CATEGORIES: dict[str, AppCategory] = {
    "SOCIAL": AppCategory.SOCIAL,
    "DATING": AppCategory.SOCIAL,
    "COMMUNICATION": AppCategory.COMMUNICATION,
    "VIDEO_PLAYERS": AppCategory.VIDEO,
    "ENTERTAINMENT": AppCategory.VIDEO,
    MUSIC: AppCategory.VIDEO,
    "EDUCATION": AppCategory.LEARNING,
    "BOOKS_AND_REFERENCE": AppCategory.LEARNING,
    "TOOLS": AppCategory.TOOLS,
    "PRODUCTIVITY": AppCategory.TOOLS,
    "PERSONALIZATION": AppCategory.TOOLS,
    "PHOTOGRAPHY": AppCategory.TOOLS,
    "WEATHER": AppCategory.TOOLS,
    "MAPS_AND_NAVIGATION": AppCategory.TOOLS,
}

_tried: TtlCache[bool] = TtlCache(ttl_s=10 * 60, max_items=5000)


class PlayError(Exception):
    """Pagina nu s-a putut citi acum. Textul e un cod scurt, bun de logat; nu poartă numele pachetului."""


@dataclass(frozen=True)
class AppInfo:
    """Coloanele din `app_items`. `found` fals: aplicația nu are pagină în Google Play."""

    found: bool
    title: str | None = None
    developer: str | None = None
    category: str = AppCategory.OTHER.value
    genre: str | None = None
    pegi: int | None = None              # None și la „Se recomandă acordul părinților”
    description: str | None = None
    image_url: str | None = None
    purchases: bool = False
    ads: bool = False


def is_package(text: str) -> bool:
    return len(text) <= PACKAGE_LENGTH and _PACKAGE.fullmatch(text) is not None


def resting(package: str) -> bool:
    """Pagina lui n-a răspuns de curând: nu o mai cerem 10 minute."""
    return _tried.get(package) is not None


def info(db: Session, package: str, now: datetime) -> AppInfo | None:
    """Datele aplicației, cu o încercare la Google Play dacă lipsesc sau sunt vechi. None = nu știm acum nimic.

    Nu ține conexiunea la bază cât așteaptă rețeaua: face commit înainte.
    """
    row = db.scalar(select(AppItem).where(AppItem.package == package).execution_options(populate_existing=True))
    known = None if row is None else AppInfo(**{name: getattr(row, name) for name in AppInfo.__dataclass_fields__})
    if (row is not None and now - row.fetched_at < REFRESH_AFTER) or resting(package):
        return known
    db.commit()
    started = time.monotonic()
    try:
        found = fetch(package)
    except PlayError as exc:
        _tried.put(package, True)
        log.warning("kids.play_failed reason=%s ms=%d", exc, int((time.monotonic() - started) * 1000))
        return known
    _save(package, found, now)
    return found


def _save(package: str, found: AppInfo, now: datetime) -> None:
    """În tranzacția lui, ca la YouTube: un eșec aici nu strică verificarea."""
    values = {**asdict(found), "fetched_at": now}
    try:
        with session_scope() as own:
            own.execute(
                insert(AppItem)
                .values(package=package, **values)
                .on_conflict_do_update(index_elements=[AppItem.package], set_=values)
            )
    except SQLAlchemyError as exc:
        log.warning("kids.play_cache_failed type=%s", type(exc).__name__)


# ------------------------------------------------------------- pagina


def fetch(package: str) -> AppInfo:
    """Citește pagina. `PlayError` la orice în afară de o pagină bună sau un „nu există” limpede."""
    if not is_package(package):
        raise PlayError("bad_package")
    status, page = _get({"id": package, "hl": "ro", "gl": "RO"})
    if status == httpx.codes.NOT_FOUND:
        return AppInfo(found=False)
    if status != httpx.codes.OK:      # și o redirecționare: nu mergem după ea pe alt domeniu
        raise PlayError(f"status_{status}")
    return parse(page)


def _get(params: dict[str, str]) -> tuple[int, str]:
    deadline = time.monotonic() + _TOTAL_S
    body = bytearray()
    try:
        with httpx.stream("GET", _PAGE, params=params, timeout=_TIMEOUT_S, follow_redirects=False) as response:
            if response.status_code != httpx.codes.OK:
                return response.status_code, ""
            for chunk in response.iter_bytes():
                body += chunk
                if len(body) > _MAX_BYTES:
                    raise PlayError("too_big")
                if time.monotonic() > deadline:
                    raise PlayError("too_slow")
    except httpx.HTTPError as exc:
        raise PlayError(type(exc).__name__) from None
    return httpx.codes.OK, body.decode("utf-8", errors="replace")


def parse(page: str) -> AppInfo:
    data = _json_ld(page)
    title = _text(data.get("name"), APP_TITLE_LENGTH)
    if not title:
        raise PlayError("no_title")
    author, image = data.get("author"), data.get("image")
    genre = _text(data.get("applicationCategory"), 80)
    rating = _PEGI.search(str(data.get("contentRating") or ""))
    long_text = _LONG_TEXT.search(page)
    short = _text(data.get("description"), _DESCRIPTION_MAX) or ""
    more = _text(_TAG.sub(" ", long_text.group(1)), _DESCRIPTION_MAX) if long_text else None
    return AppInfo(
        found=True,
        title=title,
        developer=_text(author.get("name"), APP_TITLE_LENGTH) if isinstance(author, dict) else None,
        category=_category(genre or "").value,
        genre=genre,
        pegi=int(rating.group(1)) if rating else None,
        description=_text(f"{short} {more or ''}", _DESCRIPTION_MAX),
        image_url=f"{image}=s128" if _is_icon(image) else None,
        purchases=_PURCHASES.search(page) is not None,
        ads=_ADS.search(page) is not None,
    )


def _json_ld(page: str) -> dict[str, Any]:
    for block in _JSON_LD.findall(page):
        try:
            data = json.loads(block)
        except ValueError:
            continue
        if isinstance(data, dict) and data.get("@type") == "SoftwareApplication":
            return data
    raise PlayError("no_data")


def _category(genre: str) -> AppCategory:
    if genre == "GAME" or genre.startswith("GAME_"):
        return AppCategory.GAME
    return _CATEGORIES.get(genre, AppCategory.OTHER)


def _is_icon(image: object) -> bool:
    """Doar de pe serverul de imagini Google Play: adresa ajunge în telefonul tutorelui."""
    return (
        isinstance(image, str) and image.startswith(_IMAGES) and len(image) < _IMAGE_MAX - 10 and "=" not in image
    )


def _text(raw: object, limit: int) -> str | None:
    """Text pe un rând, fără entități HTML și fără caractere ascunse."""
    if not isinstance(raw, str):
        return None
    flat = clean(html.unescape(raw))
    return flat[:limit].rstrip() or None


def clean(text: str) -> str:
    return " ".join("".join(char if char.isprintable() else " " for char in text).split())


# ------------------------------------------------------------- ce se afișează


def rows(db: Session, packages: Collection[str]) -> dict[str, AppItem]:
    """Doar ce știm deja: o listă de pe ecran nu așteaptă Google Play."""
    if not packages:
        return {}
    found = db.scalars(
        select(AppItem).where(AppItem.package.in_(packages)).execution_options(populate_existing=True)
    )
    return {row.package: row for row in found}


def items_out(db: Session, packages: Collection[str], kid_id: str | None = None) -> dict[str, ItemOut]:
    """Aplicațiile gata de afișat: numele din Google Play, altfel cel de pe telefonul copilului, altfel pachetul.

    Fără `kid_id` nu căutăm numele pe telefoane: ar putea fi al altei familii.
    """
    if not packages:
        return {}
    known = rows(db, packages)
    on_phone: dict[str, str] = {}
    if kid_id is not None:
        found = db.execute(
            select(KidApp.package, KidApp.title).where(KidApp.kid_id == kid_id, KidApp.package.in_(packages))
        )
        on_phone = {package: title for package, title in found}
    return {
        package: ItemOut(
            kind=TargetKind.APP,
            target=package,
            title=(item.title if item else None) or on_phone.get(package) or package,
            channel_title=item.developer if item else None,
            image_url=item.image_url if item else None,
        )
        for package in packages
        for item in (known.get(package),)
    }
