"""Corpul răspunsului, citit cu limită, și textul vizibil al paginii (BeautifulSoup).

Limita se aplică după decomprimare, iar decomprimarea are și ea limită, ca o pagină
„bombă” (câțiva KB gzip care se umflă la sute de MB) să nu umple memoria serverului.
"""

from __future__ import annotations

import zlib
from collections.abc import AsyncIterator
from dataclasses import dataclass

from bs4 import BeautifulSoup

MAX_BODY_BYTES = 1_000_000
TEXT_CHARS = 4000
TITLE_CHARS = 300
DESCRIPTION_CHARS = 500

_HIDDEN_TAGS = ("script", "style", "noscript", "template", "svg", "iframe", "object", "head")
_IDENTITY = frozenset({"", "identity"})
_ZLIB_ENCODINGS = frozenset({"gzip", "x-gzip", "deflate"})
_ZLIB_AUTO_HEADER = zlib.MAX_WBITS | 32  # acceptă și antet gzip, și antet zlib


class BodyError(Exception):
    """Corpul nu se poate citi în siguranță (codare necunoscută, gzip stricat)."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


@dataclass(frozen=True)
class PageText:
    title: str
    description: str
    text: str


def _squash(value: str, limit: int) -> str:
    return " ".join(value.split())[:limit]


async def read_limited(chunks: AsyncIterator[bytes], content_encoding: str) -> bytes:
    """Citește cel mult MAX_BODY_BYTES (comprimat și decomprimat), apoi se oprește."""
    encoding = content_encoding.strip().lower()
    if encoding in _IDENTITY:
        decompressor = None
    elif encoding in _ZLIB_ENCODINGS:
        decompressor = zlib.decompressobj(_ZLIB_AUTO_HEADER)
    else:
        raise BodyError("unsupported_encoding")

    parts: list[bytes] = []
    size = 0
    raw_size = 0
    async for chunk in chunks:
        raw_size += len(chunk)
        pending = chunk
        while pending and size < MAX_BODY_BYTES:
            if decompressor is None:
                data, pending = pending, b""
            else:
                try:
                    data = decompressor.decompress(pending, MAX_BODY_BYTES - size)
                except zlib.error as exc:
                    raise BodyError("bad_compression") from exc
                pending = decompressor.unconsumed_tail
            parts.append(data)
            size += len(data)
            if not data and pending:
                break  # decompresorul nu mai avansează
        if size >= MAX_BODY_BYTES or raw_size >= MAX_BODY_BYTES:
            break
    return b"".join(parts)[:MAX_BODY_BYTES]


def _meta_description(soup: BeautifulSoup) -> str:
    for attrs in ({"name": "description"}, {"property": "og:description"}):
        tag = soup.find("meta", attrs=attrs)
        content = tag.get("content") if tag is not None else None
        if isinstance(content, str) and content.strip():
            return content
    return ""


def html_text(body: bytes) -> PageText:
    """Titlul, descrierea și primele TEXT_CHARS caractere de text vizibil."""
    soup = BeautifulSoup(body, "html.parser")
    title = soup.title.get_text(" ", strip=True) if soup.title is not None else ""
    description = _meta_description(soup)
    for tag in soup(_HIDDEN_TAGS):
        tag.decompose()
    return PageText(
        title=_squash(title, TITLE_CHARS),
        description=_squash(description, DESCRIPTION_CHARS),
        text=_squash(soup.get_text(" "), TEXT_CHARS),
    )


def plain_text(body: bytes, charset: str | None) -> PageText:
    try:
        decoded = body.decode(charset or "utf-8", errors="replace")
    except LookupError:
        decoded = body.decode("utf-8", errors="replace")
    return PageText(title="", description="", text=_squash(decoded, TEXT_CHARS))
