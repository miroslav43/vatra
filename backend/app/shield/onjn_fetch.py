"""Descărcarea listei negre ONJN (un fișier TXT, un domeniu pe linie), cu limite.

- doar https, la adresa din `ONJN_LIST_URL`; redirecționările se urmează de mână, cel mult 3,
  și doar pe același host, tot prin https;
- cel mult 15 s în total și cel mult 2 MB citiți (lista are ~60 KB);
- User-Agent generic, fără proxy sau certificate din mediu.

O eroare devine `ListDownloadError` cu un cod scurt (`http_403`, `too_large`, `network`…), singurul
lucru care ajunge în log; URL-ul și conținutul nu se loghează.
"""

from __future__ import annotations

import time
from urllib.parse import urljoin, urlsplit

import httpx

TOTAL_TIMEOUT_S = 15.0
MAX_BYTES = 2 * 1024 * 1024
MAX_REDIRECTS = 3
REDIRECT_CODES = frozenset({301, 302, 303, 307, 308})
HTTP_OK = 200
USER_AGENT = "Mozilla/5.0 (compatible; ListSync/1.0)"
REQUEST_HEADERS = {
    "User-Agent": USER_AGENT,
    "Accept": "text/plain,*/*;q=0.5",
    "Accept-Encoding": "identity",
}


class ListDownloadError(Exception):
    """Descărcarea a eșuat; `reason` e un cod scurt, fără URL și fără conținut."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


def _next_url(current: str, location: str | None, host: str) -> str:
    if not location:
        raise ListDownloadError("redirect_without_location")
    target = urljoin(current, location)
    parts = urlsplit(target)
    if parts.scheme != "https" or parts.hostname != host:
        raise ListDownloadError("redirect_other_host")
    return target


def _declared_too_large(response: httpx.Response) -> bool:
    try:
        return int(response.headers.get("content-length", "0")) > MAX_BYTES
    except ValueError:
        return False


def _read_capped(response: httpx.Response, deadline: float) -> bytes:
    if _declared_too_large(response):
        raise ListDownloadError("too_large")
    chunks: list[bytes] = []
    size = 0
    for chunk in response.iter_bytes():
        size += len(chunk)
        if size > MAX_BYTES:
            raise ListDownloadError("too_large")
        if time.monotonic() > deadline:
            raise ListDownloadError("timeout")
        chunks.append(chunk)
    return b"".join(chunks)


def _get(client: httpx.Client, url: str, host: str, deadline: float) -> str:
    current = url
    for _ in range(MAX_REDIRECTS + 1):
        with client.stream("GET", current) as response:
            if response.status_code in REDIRECT_CODES:
                current = _next_url(current, response.headers.get("location"), host)
                continue
            if response.status_code != HTTP_OK:
                raise ListDownloadError(f"http_{response.status_code}")
            body = _read_capped(response, deadline)
        # Lista e ASCII; un octet stricat strică doar linia lui (respinsă la citire), nu tot fișierul.
        return body.decode("utf-8", errors="replace")
    raise ListDownloadError("too_many_redirects")


def download_list(url: str) -> str:
    """Textul listei de la `url` (https). Ridică ListDownloadError la orice abatere."""
    parts = urlsplit(url)
    if parts.scheme != "https" or not parts.hostname:
        raise ListDownloadError("bad_url")
    deadline = time.monotonic() + TOTAL_TIMEOUT_S
    try:
        with httpx.Client(
            timeout=TOTAL_TIMEOUT_S,
            follow_redirects=False,
            trust_env=False,
            headers=REQUEST_HEADERS,
        ) as client:
            return _get(client, url, parts.hostname, deadline)
    except httpx.TimeoutException as exc:
        raise ListDownloadError("timeout") from exc
    except httpx.HTTPError as exc:
        raise ListDownloadError("network") from exc
