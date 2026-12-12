"""Țintele zonei copilului: ce e la un link și cum se afișează un video, un canal, un site sau o aplicație.

Datele publice stau în `youtube_items`: reîmprospătate după 7 zile, niciodată arătate după 30. Cache-ul se
scrie în tranzacția lui, deci o rută de citire nu trebuie să facă commit. Un ID care nu a răspuns nu se
mai cere 10 minute: `GET /me/kid/policy` vine la 10 secunde și nu trebuie să aștepte YouTube.
Nu spunem că un video e „sigur” și nu-i deducem categoria.
"""

from __future__ import annotations

import logging
import re
from collections.abc import Iterable, Sequence
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
from urllib.parse import parse_qs, urlsplit

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.contracts_kids import ItemOut, LookupResponse, TargetKind
from app.db import session_scope
from app.db_kids import TITLE_LENGTH, URL_LENGTH, YoutubeItem
from app.kids import youtube_api as api
from app.kids.phone import catalog
from app.kids.youtube_api import TtlCache, YoutubeError, YtData
from app.shield.names import is_valid_domain, verdict_key

__all__ = [
    "YoutubeError", "channel_videos", "items_out", "known", "lookup", "normalize_target", "require_search", "search",
]

log = logging.getLogger("vatra.kids.youtube")

Target = tuple[TargetKind, str]

REFRESH_AFTER = timedelta(days=7)
MAX_AGE = timedelta(days=30)
_FALLBACK_TITLES = {TargetKind.VIDEO: "Video YouTube", TargetKind.CHANNEL: "Canal YouTube"}
_FREE_PER_CALL = 8   # fără cheie, fiecare titlu e o cerere separată; restul vin la următoarea întrebare

_VIDEO_ID = re.compile(r"[A-Za-z0-9_-]{11}")
_CHANNEL_ID = re.compile(r"UC[A-Za-z0-9_-]{22}")
_HANDLE = re.compile(r"@[\w.·-]{3,60}")
_YOUTUBE_HOSTS = frozenset(
    {"youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be", "youtube-nocookie.com"}
)
_VIDEO_PATHS = frozenset({"shorts", "live", "embed", "v"})

_BAD_LINK = "Nu am înțeles linkul. Lipește adresa unui video, a unui canal sau a unui site."
_BAD_APP = "Nu am înțeles ce aplicație e. Alege-o din lista telefonului."
_NOT_TARGET = "Pe YouTube se aprobă video-uri și canale. Lipește linkul unui video sau al unui canal."
_NEEDS_KEY_HANDLE = (
    "Canalele după @nume nu se pot căuta încă pe acest server. "
    "Lipește linkul care începe cu youtube.com/channel/UC… sau linkul unui video."
)
_NEEDS_KEY_SEARCH = "Căutarea pe YouTube nu este pornită încă pe acest server."

_tried: TtlCache[bool] = TtlCache(ttl_s=10 * 60, max_items=5000)
_searches: TtlCache[tuple[ItemOut, ...]] = TtlCache(ttl_s=15 * 60, max_items=200)
_channels: TtlCache[tuple[ItemOut, ...]] = TtlCache(ttl_s=10 * 60, max_items=200)


# ------------------------------------------------------------- linkurile


def _site(host: str) -> str:
    """Domeniul curat. YouTube nu e un „site”: aprobat așa, ar deschide tot ce e pe el."""
    try:
        name = verdict_key(host.encode("idna").decode("ascii"))
    except UnicodeError:
        raise YoutubeError(422, _BAD_LINK) from None
    if not is_valid_domain(name):
        raise YoutubeError(422, _BAD_LINK)
    if name in _YOUTUBE_HOSTS:
        raise YoutubeError(422, _NOT_TARGET)
    return name


def _parse(raw: str) -> tuple[TargetKind, str]:
    """(felul, ținta) dintr-un link, un ID sau un domeniu. La CHANNEL ținta poate fi și `@nume`."""
    text = raw.strip()
    if _CHANNEL_ID.fullmatch(text) or _HANDLE.fullmatch(text):
        return TargetKind.CHANNEL, text
    if _VIDEO_ID.fullmatch(text):
        return TargetKind.VIDEO, text
    try:
        parts = urlsplit(text if "://" in text else f"https://{text}")
        host = parts.hostname or ""
    except ValueError:
        raise YoutubeError(422, _BAD_LINK) from None
    if parts.scheme not in ("http", "https"):
        raise YoutubeError(422, _BAD_LINK)
    key = verdict_key(host)
    if key not in _YOUTUBE_HOSTS:
        return TargetKind.SITE, _site(host)
    path = [part for part in parts.path.split("/") if part]
    video = channel = ""
    if key == "youtu.be":
        video = path[0] if path else ""
    elif path and path[0] == "watch":
        video = (parse_qs(parts.query).get("v") or [""])[0]
    elif len(path) >= 2 and path[0] in _VIDEO_PATHS:
        video = path[1]
    elif len(path) >= 2 and path[0] == "channel":
        channel = path[1]
    elif path and _HANDLE.fullmatch(path[0]):
        return TargetKind.CHANNEL, path[0]
    if _VIDEO_ID.fullmatch(video):
        return TargetKind.VIDEO, video
    if _CHANNEL_ID.fullmatch(channel):
        return TargetKind.CHANNEL, channel
    raise YoutubeError(422, _NOT_TARGET)


def normalize_target(kind: TargetKind, raw: str) -> str:
    """Forma în care ținta stă în bază: ID de video, ID de canal, domeniu sau pachet. Altceva: 422."""
    if kind is TargetKind.APP:
        if not catalog.is_package(raw.strip()):
            raise YoutubeError(422, _BAD_APP)
        return raw.strip()
    if kind is TargetKind.SITE:
        text = raw.strip()
        try:
            return _site(urlsplit(text if "://" in text else f"https://{text}").hostname or "")
        except ValueError:
            raise YoutubeError(422, _BAD_LINK) from None
    found, target = _parse(raw)
    if found is not kind or target.startswith("@"):
        raise YoutubeError(422, _NOT_TARGET)
    return target


# ------------------------------------------------------------- cache-ul


def _row_data(row: YoutubeItem) -> YtData:
    return YtData(
        kind=TargetKind(row.kind),
        youtube_id=row.youtube_id,
        title=row.title,
        channel_id=row.channel_id,
        channel_title=row.channel_title,
        image_url=row.image_url,
        duration_s=row.duration_s,
        embeddable=row.embeddable,
        made_for_kids=row.made_for_kids,
    )


def _is_fresh(row: YoutubeItem, now: datetime) -> bool:
    """Un video aflat fără cheie nu spune dacă e „Made for Kids”: cu cheie, îl cerem din nou."""
    if api.has_key() and row.kind == TargetKind.VIDEO.value and row.made_for_kids is None:
        return False
    return now - row.fetched_at < REFRESH_AFTER


def _cached(db: Session, targets: Iterable[Target], now: datetime) -> tuple[dict[Target, YtData], set[Target]]:
    """(datele mai noi de 30 de zile, cele care nu cer reîmprospătare)."""
    wanted = set(targets)
    if not wanted:
        return {}, set()
    rows = db.scalars(
        select(YoutubeItem).where(
            YoutubeItem.youtube_id.in_({target for _, target in wanted}), YoutubeItem.fetched_at > now - MAX_AGE
        ).execution_options(populate_existing=True)
    )
    data: dict[Target, YtData] = {}
    fresh: set[Target] = set()
    for row in rows:
        key = (TargetKind(row.kind), row.youtube_id)
        if key in wanted:
            data[key] = _row_data(row)
            if _is_fresh(row, now):
                fresh.add(key)
    return data, fresh


def _save(items: Iterable[YtData], now: datetime) -> None:
    """Scrie în cache, în tranzacția lui. Un eșec aici nu strică răspunsul."""
    rows = {(item.kind.value, item.youtube_id): item for item in items}
    if not rows:
        return
    values = [
        {
            "kind": kind,
            "youtube_id": youtube_id,
            "title": item.title[:TITLE_LENGTH],
            "channel_id": item.channel_id,
            "channel_title": item.channel_title[:TITLE_LENGTH] if item.channel_title else None,
            "image_url": item.image_url if item.image_url and len(item.image_url) <= URL_LENGTH else None,
            "duration_s": item.duration_s,
            "embeddable": item.embeddable,
            "made_for_kids": item.made_for_kids,
            "fetched_at": now,
        }
        for (kind, youtube_id), item in sorted(rows.items())
    ]
    statement = insert(YoutubeItem).values(values)
    new = statement.excluded
    updates = {name: new[name] for name in values[0] if name not in ("kind", "youtube_id")}
    for name in ("channel_id", "duration_s", "embeddable", "made_for_kids"):  # oEmbed și RSS nu le știu pe toate
        updates[name] = func.coalesce(new[name], getattr(YoutubeItem, name))
    try:
        with session_scope() as own:
            own.execute(
                statement.on_conflict_do_update(
                    index_elements=[YoutubeItem.kind, YoutubeItem.youtube_id], set_=updates
                )
            )
    except SQLAlchemyError as exc:
        log.warning("youtube.cache_failed count=%d type=%s", len(values), type(exc).__name__)


def _fetch_one(target: Target) -> list[YtData]:
    """Fără cheie: un video prin oEmbed, un canal prin feed (cu tot cu ultimele lui video-uri)."""
    kind, youtube_id = target
    if kind is TargetKind.VIDEO:
        return [api.oembed(youtube_id)]
    channel, videos = api.feed(youtube_id)
    return [channel, *videos]


def _fetch_one_or_none(target: Target) -> list[YtData]:
    try:
        return _fetch_one(target)
    except YoutubeError:
        return []


def _fetch(targets: Sequence[Target]) -> dict[Target, YtData]:
    """Cere de la YouTube ce lipsește; ce nu se poate afla lipsește și din răspuns."""
    found: list[YtData] = []
    if api.has_key():
        for kind, call in ((TargetKind.VIDEO, api.api_videos), (TargetKind.CHANNEL, api.api_channels)):
            ids = [youtube_id for wanted, youtube_id in targets if wanted is kind]
            try:
                found.extend(call(ids).values() if ids else ())
            except YoutubeError:
                continue
    else:
        targets = targets[:_FREE_PER_CALL]
        with ThreadPoolExecutor(max_workers=_FREE_PER_CALL) as pool:
            for items in pool.map(_fetch_one_or_none, targets):
                found.extend(items)
    for kind, youtube_id in targets:
        _tried.put(f"{kind.value}:{youtube_id}", True)
    return {(item.kind, item.youtube_id): item for item in found}


def known(db: Session, targets: Iterable[Target], now: datetime) -> dict[Target, YtData]:
    """Ce știm despre video-uri și canale, cu o încercare la YouTube pentru ce lipsește. Nu aruncă."""
    wanted = list(dict.fromkeys(target for target in targets if target[0] in _FALLBACK_TITLES))
    data, fresh = _cached(db, wanted, now)
    missing = [
        target for target in wanted
        if target not in fresh and _tried.get(f"{target[0].value}:{target[1]}") is None
    ]
    if missing:
        fetched = _fetch(missing)
        _save(fetched.values(), now)
        data.update({target: item for target, item in fetched.items() if target in missing})
    return data


# ------------------------------------------------------------- ce se afișează


def _item(target: Target, data: YtData | None) -> ItemOut:
    kind, value = target
    if kind is TargetKind.SITE:
        return ItemOut(kind=kind, target=value, title=value)
    image = f"https://i.ytimg.com/vi/{value}/hqdefault.jpg" if kind is TargetKind.VIDEO else None
    if data is None:
        return ItemOut(kind=kind, target=value, title=_FALLBACK_TITLES[kind], image_url=image)
    return ItemOut(
        kind=kind,
        target=value,
        title=data.title or _FALLBACK_TITLES[kind],
        channel_id=data.channel_id,
        channel_title=data.channel_title,
        image_url=data.image_url or image,
        duration_s=data.duration_s,
        embeddable=data.embeddable,
    )


def items_out(
    db: Session, targets: Iterable[Target], now: datetime, kid_id: str | None = None
) -> dict[Target, ItemOut]:
    """Țintele gata de afișat, fiecare cu un titlu. `kid_id`: pentru numele aplicațiilor de pe telefonul lui."""
    wanted = list(dict.fromkeys(targets))
    apps = catalog.items_out(db, [value for kind, value in wanted if kind is TargetKind.APP], kid_id)
    data = known(db, [target for target in wanted if target[0] is not TargetKind.APP], now)
    return {
        target: apps[target[1]] if target[0] is TargetKind.APP else _item(target, data.get(target)) for target in wanted
    }


def lookup(db: Session, raw: str, now: datetime) -> LookupResponse:
    """Ce e la linkul acesta: 422 link de neînțeles, 404 inexistent, 503 YouTube nu răspunde."""
    kind, value = _parse(raw)
    if kind is TargetKind.SITE:
        return LookupResponse(item=_item((kind, value), None))
    if value.startswith("@"):
        if not api.has_key():
            raise YoutubeError(503, _NEEDS_KEY_HANDLE)
        data = api.api_channel_by_handle(value)
        _save([data], now)
        return LookupResponse(item=_item((kind, data.youtube_id), data))
    data = _require(db, (kind, value), now)
    channel = None
    if kind is TargetKind.VIDEO and data.channel_id:
        key = (TargetKind.CHANNEL, data.channel_id)
        found = known(db, [key], now).get(key)
        channel = _item(
            key, found or YtData(TargetKind.CHANNEL, data.channel_id, data.channel_title or "", data.channel_id)
        )
    return LookupResponse(item=_item((kind, value), data), channel=channel)


def _require(db: Session, target: Target, now: datetime) -> YtData:
    """Ca `known`, dar spune omului de ce nu merge linkul lui."""
    data, fresh = _cached(db, [target], now)
    if target in fresh:
        return data[target]
    kind, youtube_id = target
    try:
        if api.has_key():
            items = list((api.api_videos if kind is TargetKind.VIDEO else api.api_channels)([youtube_id]).values())
        else:
            items = _fetch_one(target)
    except YoutubeError as exc:
        if exc.http_status == 503 and target in data:
            return data[target]
        raise
    _save(items, now)
    for item in items:
        if (item.kind, item.youtube_id) == target:
            return item
    raise YoutubeError(404, api.NO_VIDEO if kind is TargetKind.VIDEO else api.NO_CHANNEL)


def _playable(ids: Sequence[str], now: datetime) -> tuple[ItemOut, ...]:
    """Video-urile în ordinea dată, fără cele private, șterse sau care nu pot porni în aplicație."""
    data = api.api_videos(ids)
    _save(data.values(), now)
    found = (data.get(video_id) for video_id in dict.fromkeys(ids))
    return tuple(
        _item((item.kind, item.youtube_id), item) for item in found if item is not None and item.embeddable is not False
    )


def channel_videos(db: Session, channel_id: str, now: datetime) -> list[ItemOut]:
    """Ultimele video-uri ale canalului; dacă Data API nu merge, rămâne feed-ul public."""
    cached = _channels.get(channel_id)
    if cached is not None:
        return list(cached)
    items: tuple[ItemOut, ...] | None = None
    if api.has_key():
        try:
            items = _playable(api.api_uploads(channel_id), now)
        except YoutubeError as exc:
            if exc.http_status == 404:
                raise
    if items is None:
        channel, videos = api.feed(channel_id)
        _save([channel, *videos], now)
        items = tuple(_item((video.kind, video.youtube_id), video) for video in videos)
    _channels.put(channel_id, items)
    return list(items)


def require_search() -> None:
    if not api.has_key():
        raise YoutubeError(503, _NEEDS_KEY_SEARCH)


def search(db: Session, query: str, now: datetime) -> list[ItemOut]:
    """Căutarea cu filtru strict. Aceeași căutare din ultimele 15 minute nu mai consumă din cotă."""
    require_search()
    key = " ".join(query.casefold().split())
    cached = _searches.get(key)
    if cached is None:
        cached = _playable(api.api_search(query), now)
        _searches.put(key, cached)
    return list(cached)


def details(kind: TargetKind, youtube_id: str) -> api.YtDetails | None:
    """Descrierea, pentru judecător; None fără cheie sau când YouTube nu răspunde."""
    if not api.has_key():
        return None
    try:
        return api.api_details(kind, youtube_id)
    except YoutubeError:
        return None
