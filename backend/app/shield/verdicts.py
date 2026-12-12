"""Accesul la `domain_verdicts` (sincron; din cod async se cheamă prin run_in_threadpool).

Tabelul nu are nicio coloană despre membri: verdictul ține de domeniu, nu de cine a întrebat.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime, timedelta

from sqlalchemy import or_, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.companions.thresholds import AI_VERDICT_DAYS
from app.contracts import Category, VerdictSource
from app.db import DomainVerdict, utcnow
from app.shield import policy
from app.shield.names import suffix_candidates

log = logging.getLogger("vatra.shield.verdicts")


@dataclass(frozen=True)
class StoredVerdict:
    domain: str
    category: Category
    confidence: float
    source: VerdictSource

    def to_verdict(self) -> policy.Verdict:
        return policy.verdict(self.category, self.confidence, self.source)

    @property
    def blocking(self) -> bool:
        return policy.is_blocking(self.category, self.confidence)


def _stored(row: DomainVerdict) -> StoredVerdict | None:
    category = policy.parse_category(row.category)
    source = policy.parse_source(row.source)
    if category is None or source is None:
        log.warning("shield.verdict_invalid_row category_or_source_unknown")
        return None
    return StoredVerdict(row.domain, category, float(row.confidence), source)


def _active(db: Session, domains: tuple[str, ...], now: datetime) -> dict[str, StoredVerdict]:
    rows = db.scalars(
        select(DomainVerdict).where(
            DomainVerdict.domain.in_(domains),
            or_(DomainVerdict.expires_at.is_(None), DomainVerdict.expires_at > now),
        )
    ).all()
    stored = (_stored(row) for row in rows)
    return {item.domain: item for item in stored if item is not None}


def find_verdict(db: Session, key: str) -> StoredVerdict | None:
    """Verdictul neexpirat care se aplică domeniului.

    Ordinea: verdictul unui om (REVIEW) pe exact acest domeniu; apoi un verdict care blochează,
    de la sufixul cel mai specific la cel mai larg (listele acoperă subdomeniile); apoi orice
    alt verdict pe exact acest domeniu. Un verdict nonblocant al unui domeniu-părinte nu se
    moștenește: subdomeniul se clasifică separat.
    """
    candidates = suffix_candidates(key)
    found = _active(db, candidates, utcnow())
    exact = found.get(key)
    if exact is not None and exact.source == VerdictSource.REVIEW:
        return exact
    for domain in candidates:
        item = found.get(domain)
        if item is not None and item.blocking:
            return item
    return exact


def find_blocking(db: Session, keys: tuple[str, ...]) -> StoredVerdict | None:
    """Primul domeniu din `keys` (de ex. lanțul de redirecționări) acoperit de un verdict care blochează."""
    for key in keys:
        item = find_verdict(db, key)
        if item is not None and item.blocking:
            return item
    return None


def save_ai_verdict(db: Session, key: str, category: Category, confidence: float) -> None:
    """Salvează verdictul AI pentru AI_VERDICT_DAYS. Nu suprascrie niciodată un rând LIST."""
    now = utcnow()
    values = {
        "domain": key,
        "category": category.value,
        "confidence": confidence,
        "source": VerdictSource.AI.value,
        "decided_at": now,
        "expires_at": now + timedelta(days=AI_VERDICT_DAYS),
    }
    table = DomainVerdict.__table__
    statement = (
        insert(table)
        .values(values)
        .on_conflict_do_update(
            index_elements=[table.c.domain],
            set_={name: value for name, value in values.items() if name != "domain"},
            where=table.c.source != VerdictSource.LIST.value,
        )
    )
    db.execute(statement)
