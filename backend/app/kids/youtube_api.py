"""Cererile către YouTube: Data API v3 (cu cheie), oEmbed și feed-ul RSS al canalului (fără cheie).

Doar date publice, din rutele oficiale; nu citim pagini. Cheia stă în antetul X-Goog-Api-Key, nu în URL.
Fiecare eșec devine `YoutubeError`, cu un mesaj pentru om. În log: operația, codul HTTP și durata.
"""

from __future__ import annotations

import logging
import re
import threading
import time
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from typing import Any, Generic, TypeVar
from xml.etree import ElementTree

import httpx

from app.config_kids import kids_settings
from app.contracts_kids import TargetKind

log = logging.getLogger("vatra.kids.youtube")
for _name in ("httpx", "httpcore"):  # ar scrie URL-urile, deci căutările și ID-urile
    logging.getLogger(_name).setLevel(logging.WARNING)

TIMEOUT_S = 5.0
IDS_PER_CALL = 50
SEARCH_RESULTS = 20
CHANNEL_RESULTS = 25
_MAX_FEED_BYTES = 2_000_000

_API = "https://www.googleapis.com/youtube/v3/"
_OEMBED = "https://www.youtube.com/oembed"
_FEED = "https://www.youtube.com/feeds/videos.xml"
_NS = {
    "a": "http://www.w3.org/2005/Atom",
    "yt": "http://www.youtube.com/xml/schemas/2015",
    "media": "http://search.yahoo.com/mrss/",
}
_DURATION = re.compile(r"P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?")

UNAVAILABLE = "YouTube nu răspunde acum. Încearcă din nou peste câteva minute."
NO_VIDEO = "Nu am găsit acest video pe YouTube. Verifică linkul."
NO_CHANNEL = "Nu am găsit acest canal pe YouTube. Verifică linkul."

T = TypeVar("T")


class YoutubeError(Exception):
    """`message` se poate arăta direct în aplicație; textul excepției nu poartă nimic din cerere."""

    def __init__(self, http_status: int, message: str) -> None:
        super().__init__(f"youtube_{http_status}")
        self.http_status = http_status
        self.message = message


@dataclass(frozen=True)
class YtData:
    """Ce știm despre un video sau un canal; câmpurile lipsă rămân None."""

    kind: TargetKind
    youtube_id: str
    title: str
    channel_id: str | None = None
    channel_title: str | None = None
    image_url: str | None = None
    duration_s: int | None = None
    embeddable: bool | None = None
    made_for_kids: bool | None = None
    age_limited: bool = False      # doar din Data API; nu stă în cache


class TtlCache(Generic[T]):
    """Un cache mic în memoria procesului: cele mai vechi intrări se uită."""

    def __init__(self, ttl_s: float, max_items: int) -> None:
        self._ttl_s = ttl_s
        self._max = max_items
        self._items: dict[str, tuple[float, T]] = {}
        self._lock = threading.Lock()

    def get(self, key: str) -> T | None:
        with self._lock:
            found = self._items.get(key)
            if found is None or time.monotonic() - found[0] >= self._ttl_s:
                self._items.pop(key, None)
                return None
            return found[1]

    def put(self, key: str, value: T) -> None:
        with self._lock:
            self._items.pop(key, None)
            if len(self._items) >= self._max:
                self._items.pop(next(iter(self._items)))
            self._items[key] = (time.monotonic(), value)


def has_key() -> bool:
    return bool(kids_settings.youtube_api_key)


def _get(operation: str, url: str, params: dict[str, Any], headers: dict[str, str] | None = None) -> httpx.Response:
    started = time.monotonic()
    try:
        response = httpx.get(url, params=params, headers=headers, timeout=TIMEOUT_S)
    except httpx.HTTPError as exc:
        log.warning("youtube.failed op=%s type=%s", operation, type(exc).__name__)
        raise YoutubeError(503, UNAVAILABLE) from None
    if response.status_code != 200:
        elapsed_ms = int((time.monotonic() - started) * 1000)
        log.info("youtube.status op=%s status=%d ms=%d", operation, response.status_code, elapsed_ms)
    return response


# ------------------------------------------------------------- cu cheie


def _api(resource: str, params: dict[str, Any]) -> list[dict[str, Any]]:
    """Un apel Data API; cota depășită, cheia greșită sau rețeaua dau 503, lista necunoscută dă 404."""
    response = _get(resource, _API + resource, params, {"X-Goog-Api-Key": kids_settings.youtube_api_key or ""})
    if response.status_code == 404:
        raise YoutubeError(404, NO_CHANNEL)
    if response.status_code != 200:
        raise YoutubeError(503, UNAVAILABLE)
    try:
        items = response.json().get("items", [])
    except (ValueError, AttributeError):
        raise YoutubeError(503, UNAVAILABLE) from None
    return [item for item in items if isinstance(item, dict)]


def _chunks(ids: Iterable[str]) -> list[list[str]]:
    unique = list(dict.fromkeys(ids))
    return [unique[start:start + IDS_PER_CALL] for start in range(0, len(unique), IDS_PER_CALL)]


def _image(snippet: dict[str, Any]) -> str | None:
    thumbs = snippet.get("thumbnails") or {}
    for size in ("high", "medium", "default"):
        url = (thumbs.get(size) or {}).get("url")
        if url:
            return str(url)
    return None


def parse_duration(raw: str | None) -> int | None:
    match = _DURATION.fullmatch(raw or "")
    if match is None:
        return None
    days, hours, minutes, seconds = (int(part or 0) for part in match.groups())
    return ((days * 24 + hours) * 60 + minutes) * 60 + seconds


def api_videos(ids: Iterable[str]) -> dict[str, YtData]:
    """Datele video-urilor care există și nu sunt private."""
    found: dict[str, YtData] = {}
    for chunk in _chunks(ids):
        params = {"part": "snippet,contentDetails,status", "id": ",".join(chunk), "maxResults": IDS_PER_CALL}
        for item in _api("videos", params):
            snippet, details, state = (item.get(part) or {} for part in ("snippet", "contentDetails", "status"))
            if state.get("privacyStatus") == "private":
                continue
            age_limited = (details.get("contentRating") or {}).get("ytRating") == "ytAgeRestricted"
            found[item["id"]] = YtData(
                kind=TargetKind.VIDEO,
                youtube_id=item["id"],
                title=snippet.get("title") or "",
                channel_id=snippet.get("channelId"),
                channel_title=snippet.get("channelTitle"),
                image_url=_image(snippet),
                duration_s=parse_duration(details.get("duration")),
                # un video cu limită de vârstă nu pornește în playerul încorporat
                embeddable=False if age_limited else state.get("embeddable"),
                made_for_kids=state.get("madeForKids"),
                age_limited=age_limited,
            )
    return found


@dataclass(frozen=True)
class YtDetails:
    """Ce mai scrie autorul despre un video sau un canal. Doar pentru judecător: nu se salvează."""

    description: str
    tags: tuple[str, ...] = ()
    age_limited: bool = False


def api_details(kind: TargetKind, youtube_id: str) -> YtDetails | None:
    """None dacă nu mai există. `age_limited` = YouTube însuși îl oprește sub 18 ani."""
    resource, part = ("videos", "snippet,contentDetails") if kind is TargetKind.VIDEO else ("channels", "snippet")
    items = _api(resource, {"part": part, "id": youtube_id})
    if not items:
        return None
    snippet, details = (items[0].get(name) or {} for name in ("snippet", "contentDetails"))
    return YtDetails(
        description=str(snippet.get("description") or ""),
        tags=tuple(str(tag) for tag in snippet.get("tags") or ()),
        age_limited=(details.get("contentRating") or {}).get("ytRating") == "ytAgeRestricted",
    )


def _channel(item: dict[str, Any]) -> YtData:
    snippet = item.get("snippet") or {}
    return YtData(
        kind=TargetKind.CHANNEL,
        youtube_id=item["id"],
        title=snippet.get("title") or "",
        channel_id=item["id"],
        channel_title=snippet.get("title"),
        image_url=_image(snippet),
    )


def api_channels(ids: Iterable[str]) -> dict[str, YtData]:
    found: dict[str, YtData] = {}
    for chunk in _chunks(ids):
        params = {"part": "snippet,contentDetails", "id": ",".join(chunk), "maxResults": IDS_PER_CALL}
        found.update({item["id"]: _channel(item) for item in _api("channels", params)})
    return found


def api_channel_by_handle(handle: str) -> YtData:
    items = _api("channels", {"part": "snippet,contentDetails", "forHandle": handle})
    if not items:
        raise YoutubeError(404, NO_CHANNEL)
    return _channel(items[0])


def api_uploads(channel_id: str) -> list[str]:
    """ID-urile ultimelor încărcări. Lista de încărcări a canalului UC… este UU…, deci nu cerem și canalul."""
    items = _api(
        "playlistItems",
        {"part": "contentDetails", "playlistId": "UU" + channel_id[2:], "maxResults": CHANNEL_RESULTS},
    )
    ids = ((item.get("contentDetails") or {}).get("videoId") for item in items)
    return [video_id for video_id in ids if video_id]


def api_search(query: str) -> list[str]:
    """ID-urile găsite, în ordinea YouTube, doar video-uri care pot porni în aplicație."""
    items = _api(
        "search",
        {
            "part": "id",
            "type": "video",
            "q": query,
            "safeSearch": "strict",
            "videoEmbeddable": "true",
            "regionCode": "RO",
            "relevanceLanguage": "ro",
            "maxResults": SEARCH_RESULTS,
        },
    )
    ids = ((item.get("id") or {}).get("videoId") for item in items)
    return [video_id for video_id in ids if video_id]


# ------------------------------------------------------------- fără cheie


def oembed(video_id: str) -> YtData:
    """Titlul și numele canalului; ID-ul canalului și „Made for Kids” nu se află de aici."""
    response = _get(
        "oembed", _OEMBED, {"url": f"https://www.youtube.com/watch?v={video_id}", "format": "json"}
    )
    if response.status_code in (400, 404):
        raise YoutubeError(404, NO_VIDEO)
    if response.status_code in (401, 403):  # există, dar autorul nu-l lasă să pornească în alte aplicații
        return YtData(TargetKind.VIDEO, video_id, title="", embeddable=False)
    if response.status_code != 200:
        raise YoutubeError(503, UNAVAILABLE)
    try:
        data = response.json()
        return YtData(
            kind=TargetKind.VIDEO,
            youtube_id=video_id,
            title=str(data.get("title") or ""),
            channel_title=data.get("author_name"),
            image_url=data.get("thumbnail_url"),
        )
    except (ValueError, AttributeError):
        raise YoutubeError(503, UNAVAILABLE) from None


def feed(channel_id: str) -> tuple[YtData, Sequence[YtData]]:
    """Canalul și ultimele lui video-uri (cel mult 15), din feed-ul public."""
    response = _get("feed", _FEED, {"channel_id": channel_id})
    if response.status_code == 404:
        raise YoutubeError(404, NO_CHANNEL)
    body = response.content
    if response.status_code != 200 or len(body) > _MAX_FEED_BYTES:
        raise YoutubeError(503, UNAVAILABLE)
    try:
        text = body.decode("utf-8")
        # ElementTree nu cere entități externe; un feed YouTube nu are DTD, deci cu DTD îl refuzăm cu totul.
        if "<!DOCTYPE" in text or "<!ENTITY" in text:
            raise YoutubeError(503, UNAVAILABLE)
        root = ElementTree.fromstring(text)
    except (UnicodeDecodeError, ElementTree.ParseError):
        raise YoutubeError(503, UNAVAILABLE) from None
    title = root.findtext("a:title", "", _NS)
    videos: list[YtData] = []
    for entry in root.findall("a:entry", _NS):
        video_id = entry.findtext("yt:videoId", "", _NS)
        if not video_id:
            continue
        thumb = entry.find("media:group/media:thumbnail", _NS)
        videos.append(
            YtData(
                kind=TargetKind.VIDEO,
                youtube_id=video_id,
                title=entry.findtext("a:title", "", _NS),
                channel_id=channel_id,
                channel_title=title or None,
                image_url=thumb.get("url") if thumb is not None else None,
            )
        )
    channel = YtData(TargetKind.CHANNEL, channel_id, title, channel_id=channel_id, channel_title=title or None)
    return channel, videos
