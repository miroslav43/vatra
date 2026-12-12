"""Listele scutului: fișierele statice (seed) și lista dinamică (`GET /shield/lists`).

Fișierele `seed/shield/*.txt` (format în docs/research/shield-lists.md): prima linie
`# sursa: …`, apoi câte un domeniu pe linie. Telefonul le are deja în assets, deci
`GET /shield/lists` trimite doar ce diferă de ele: verdictele AI și ale omului (REVIEW) și
schimbările aduse de sincronizarea ONJN (`onjn_sync.py`): domeniile apărute după fișierele din
repo și cele scoase din listă.

Versiunea listei este momentul ultimei schimbări: max(decided_at) al acestor rânduri, în
secunde epoch (rotunjit în jos, deci o cerere `since=version` poate primi din nou câteva
intrări din aceeași secundă; adăugarea e idempotentă pe telefon).
"""

from __future__ import annotations

import math
from datetime import datetime, timezone
from pathlib import Path

from sqlalchemy import ColumnElement, and_, exists, func, or_, select
from sqlalchemy.orm import Session

from app.contracts import Category, ShieldListEntry, ShieldListsResponse, VerdictSource
from app.db import DomainVerdict, utcnow
from app.db_shield_lists import ListOrigin, ShieldListMembership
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
    return parse_domain_text(path.read_text(encoding="utf-8"))


def parse_domain_text(text: str) -> tuple[tuple[str, ...], int]:
    """Domeniile unice dintr-un text cu un domeniu pe linie (ordinea din text) și liniile respinse."""
    seen: dict[str, None] = {}
    rejected = 0
    for line in text.splitlines():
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


def _membership(origin: ListOrigin) -> ColumnElement[bool]:
    return exists().where(
        and_(
            ShieldListMembership.domain == DomainVerdict.domain,
            ShieldListMembership.origin == origin.value,
        )
    )


def phone_relevant() -> ColumnElement[bool]:
    """Rândurile pe care telefonul nu le are deja în assets.

    - verdictele AI și REVIEW;
    - rândurile LIST care nu mai blochează (scoase din ONJN de sincronizare, categoria `none`);
    - rândurile LIST adăugate de sincronizare (intrare SYNC), dacă nu sunt și într-un fișier
      livrat cu aplicația (intrare SEED).
    """
    return or_(
        DomainVerdict.source != VerdictSource.LIST.value,
        DomainVerdict.category == Category.NONE.value,
        and_(_membership(ListOrigin.SYNC), ~_membership(ListOrigin.SEED)),
    )


def list_changes(db: Session, since: int) -> ShieldListsResponse:
    """Schimbările față de assets-urile telefonului, după `since` (secunde epoch; 0 = tot).

    - `add`: rândurile (`phone_relevant`) care blochează (gambling/adult, încredere ≥
      CONTENT_BLOCK, aceeași regulă ca la classify), neexpirate, schimbate după `since`;
    - `remove`: domeniile care nu mai blochează: ridicate de un om (REVIEW) sau scoase din lista
      ONJN (LIST cu categoria `none`), schimbate după `since`. Telefonul le ține ca excepții
      peste listele din assets.
    Rândurile LIST din fișierele livrate cu aplicația nu se trimit niciodată.
    """
    now = utcnow()
    relevant = phone_relevant()
    rows = db.scalars(
        select(DomainVerdict)
        .where(relevant, DomainVerdict.decided_at > _since_datetime(since))
        .order_by(DomainVerdict.decided_at, DomainVerdict.domain)
    ).all()

    add: list[ShieldListEntry] = []
    remove: list[str] = []
    lifted = (VerdictSource.REVIEW.value, VerdictSource.LIST.value)
    for row in rows:
        category = policy.parse_category(row.category)
        if category is None:
            continue
        blocking = policy.is_blocking(category, float(row.confidence))
        expired = row.expires_at is not None and row.expires_at <= now
        if blocking and not expired:
            add.append(ShieldListEntry(domain=row.domain, category=category))
        elif not blocking and row.source in lifted:
            remove.append(row.domain)

    return ShieldListsResponse(version=lists_version(db), add=add, remove=remove)


def lists_version(db: Session) -> int:
    """floor(max(decided_at)) al rândurilor `phone_relevant`, în secunde epoch; 0 dacă nu există."""
    latest = db.scalar(select(func.max(DomainVerdict.decided_at)).where(phone_relevant()))
    return math.floor(latest.timestamp()) if latest is not None else 0
