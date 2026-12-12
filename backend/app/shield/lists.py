"""Listele scutului: fișierele statice (seed) și lista dinamică (`GET /shield/lists`).

Fișierele `seed/shield/*.txt` (format în docs/research/shield-lists.md): prima linie
`# sursa: …`, apoi câte un domeniu pe linie. Telefonul le are deja în assets, deci
`GET /shield/lists` trimite doar schimbările dinamice (verdicte AI și ale omului).

Versiunea listei este momentul ultimei schimbări: max(decided_at) al verdictelor
dinamice, în secunde epoch (rotunjit în jos, deci o cerere `since=version` poate primi din
nou câteva intrări din aceeași secundă; adăugarea e idempotentă pe telefon).
"""

from __future__ import annotations

import math
from datetime import datetime, timezone
from pathlib import Path

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts import Category, ShieldListEntry, ShieldListsResponse, VerdictSource
from app.db import DomainVerdict, utcnow
from app.shield import policy
from app.shield.names import is_valid_domain

# Fișierul și categoria lui (onjn + gambling_test → gambling, adult_test → adult).
LIST_SOURCES: tuple[tuple[str, Category], ...] = (
    ("onjn.txt", Category.GAMBLING),
    ("gambling_test.txt", Category.GAMBLING),
    ("adult_test.txt", Category.ADULT),
)
MAX_SINCE = 4_102_444_800  # 2100-01-01: peste atât `since` nu are sens
_WWW = "www."


def normalize_list_line(line: str) -> str | None:
    """O linie de listă → domeniu, sau None pentru linii goale, comentarii și intrări invalide."""
    name = line.strip().replace("\r", "").lower()
    if not name or name.startswith("#"):
        return None
    if name.startswith(_WWW):
        name = name[len(_WWW):]
    return name if is_valid_domain(name) else None


def read_domain_file(path: Path) -> tuple[tuple[str, ...], int]:
    """Domeniile unice din fișier, în ordinea din fișier, și câte linii au fost respinse."""
    seen: dict[str, None] = {}
    rejected = 0
    for line in path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        domain = normalize_list_line(stripped)
        if domain is None:
            rejected += 1
        else:
            seen.setdefault(domain, None)
    return tuple(seen), rejected


def _since_datetime(since: int) -> datetime:
    return datetime.fromtimestamp(min(max(since, 0), MAX_SINCE), tz=timezone.utc)


def list_changes(db: Session, since: int) -> ShieldListsResponse:
    """Schimbările listei dinamice după `since` (secunde epoch; 0 = tot).

    - `add`: verdictele AI și REVIEW care blochează (gambling/adult, încredere ≥ CONTENT_BLOCK,
      aceeași regulă ca la classify), neexpirate, schimbate după `since`;
    - `remove`: domeniile ridicate de un om (REVIEW care nu mai blochează) după `since`.
    Rândurile LIST nu se trimit niciodată.
    """
    now = utcnow()
    dynamic = DomainVerdict.source != VerdictSource.LIST.value
    rows = db.scalars(
        select(DomainVerdict)
        .where(dynamic, DomainVerdict.decided_at > _since_datetime(since))
        .order_by(DomainVerdict.decided_at, DomainVerdict.domain)
    ).all()

    add: list[ShieldListEntry] = []
    remove: list[str] = []
    for row in rows:
        category = policy.parse_category(row.category)
        if category is None:
            continue
        blocking = policy.is_blocking(category, float(row.confidence))
        expired = row.expires_at is not None and row.expires_at <= now
        if blocking and not expired:
            add.append(ShieldListEntry(domain=row.domain, category=category))
        elif not blocking and row.source == VerdictSource.REVIEW.value:
            remove.append(row.domain)

    latest = db.scalar(select(func.max(DomainVerdict.decided_at)).where(dynamic))
    version = math.floor(latest.timestamp()) if latest is not None else 0
    return ShieldListsResponse(version=version, add=add, remove=remove)
