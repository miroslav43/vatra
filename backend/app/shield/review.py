"""Verificarea umană a contestațiilor: coada pe domenii, decizia recenzentului, statisticile.

Contestațiile (`domain_appeals`) nu au membru, deci nici recenzentul nu află cine a întrebat.
Decizia scrie în `domain_verdicts` un verdict REVIEW fără expirare:
- ALLOW → categoria `none`: nu mai blochează, iar telefoanele îl primesc în `remove`;
  refuzat (409) dacă domeniul sau un părinte al lui e în lista oficială ONJN;
- BLOCK → categoria aleasă (gambling/adult), încredere 1.
Contestațiile OPEN ale domeniului trec pe ACCEPTED (ALLOW) sau REJECTED (BLOCK). Funcțiile sunt
sincrone, primesc Session; apelantul face commit.
"""

from __future__ import annotations

from collections.abc import Sequence
from typing import Literal

from sqlalchemy import func, select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import Category, ShieldAction, VerdictSource
from app.contracts_review import (
    ReviewAppealGroup,
    ReviewAppealsResponse,
    ReviewDecisionResponse,
    ReviewStatsCounts,
    ReviewStatsResponse,
    ReviewStatusFilter,
    ReviewVerdict,
)
from app.db import AppealStatus, DomainAppeal, DomainVerdict, utcnow
from app.shield import policy
from app.shield.appeals import AUTO_REVIEW_REASON
from app.shield.lists import lists_version
from app.shield.memberships import lists_by_domain, onjn_match
from app.shield.verdicts import find_verdict

MAX_DOMAINS = 200  # câte domenii întoarce coada odată (cele mai vechi întâi)
MAX_REASONS = 10  # câte motive distincte pe domeniu
ONJN_CONFLICT = "E în lista oficială ONJN; nu se poate debloca aici."
CATEGORY_NEEDED = "Alege categoria (gambling sau adult): domeniul nu are acum un verdict care blochează."


class ReviewConflict(Exception):
    """Decizia nu se poate aplica (ALLOW pe un domeniu din ONJN)."""


class ReviewInvalid(Exception):
    """Decizia e incompletă (BLOCK fără categorie, pe un domeniu care nu blochează acum)."""


# ------------------------------------------------------------------ coada


def _groups(db: Session, status_filter: ReviewStatusFilter) -> list[tuple]:
    is_open = DomainAppeal.status == AppealStatus.OPEN.value
    query = select(
        DomainAppeal.domain,
        func.count(),
        func.count().filter(is_open),
        func.min(DomainAppeal.created_at),
        func.max(DomainAppeal.created_at),
    ).group_by(DomainAppeal.domain)
    if status_filter == "OPEN":
        query = query.where(is_open)
    query = query.order_by(func.min(DomainAppeal.created_at), DomainAppeal.domain)
    return list(db.execute(query.limit(MAX_DOMAINS + 1)).all())


def _reasons(db: Session, domains: Sequence[str], status_filter: ReviewStatusFilter) -> dict[str, list[str]]:
    query = (
        select(DomainAppeal.domain, DomainAppeal.reason)
        .where(DomainAppeal.domain.in_(domains), DomainAppeal.reason != "")
        .order_by(DomainAppeal.created_at.desc())
    )
    if status_filter == "OPEN":
        query = query.where(DomainAppeal.status == AppealStatus.OPEN.value)
    found: dict[str, list[str]] = {}
    for domain, reason in db.execute(query).all():
        current = found.get(domain, [])
        if reason not in current and len(current) < MAX_REASONS:
            found[domain] = [*current, reason]
    return found


def _verdict(db: Session, key: str) -> ReviewVerdict | None:
    stored = find_verdict(db, key)
    if stored is None:
        return None
    row = db.get(DomainVerdict, stored.domain)
    if row is None:
        return None
    lists = lists_by_domain(db, (stored.domain,)).get(stored.domain, ())
    return ReviewVerdict(
        domain=stored.domain,
        category=stored.category,
        source=stored.source,
        confidence=stored.confidence,
        decided_at=row.decided_at,
        expires_at=row.expires_at,
        action=policy.decide(stored.category, stored.confidence),
        lists=list(lists),
    )


def appeal_queue(db: Session, status_filter: ReviewStatusFilter) -> ReviewAppealsResponse:
    """Domeniile cu contestații (OPEN sau toate), cele mai vechi întâi, cu verdictul curent."""
    rows = _groups(db, status_filter)
    truncated = len(rows) > MAX_DOMAINS
    rows = rows[:MAX_DOMAINS]
    reasons = _reasons(db, [row[0] for row in rows], status_filter)
    groups = [
        ReviewAppealGroup(
            domain=domain,
            appeals=count,
            open=open_count,
            first_at=first_at,
            last_at=last_at,
            reasons=reasons.get(domain, []),
            verdict=_verdict(db, domain),
            onjn=onjn_match(db, domain) is not None,
        )
        for domain, count, open_count, first_at, last_at in rows
    ]
    return ReviewAppealsResponse(status=status_filter, domains=groups, truncated=truncated)


# ------------------------------------------------------------------ decizia


def _block_category(db: Session, key: str, requested: Category | None) -> Category:
    if requested is not None:
        return requested
    current = find_verdict(db, key)
    if current is not None and current.blocking:
        return current.category
    raise ReviewInvalid(CATEGORY_NEEDED)


def _save_review(db: Session, key: str, category: Category, confidence: float) -> None:
    values = {
        "domain": key,
        "category": category.value,
        "confidence": confidence,
        "source": VerdictSource.REVIEW.value,
        "decided_at": utcnow(),
        "expires_at": None,
    }
    table = DomainVerdict.__table__
    statement = insert(table).values(values).on_conflict_do_update(
        index_elements=[table.c.domain],
        set_={name: value for name, value in values.items() if name != "domain"},
    )
    db.execute(statement)


def _close_appeals(db: Session, key: str, status: AppealStatus) -> int:
    result = db.execute(
        update(DomainAppeal)
        .where(DomainAppeal.domain == key, DomainAppeal.status == AppealStatus.OPEN.value)
        .values(status=status.value)
        .returning(DomainAppeal.id)
    )
    return len(result.all())


def decide(
    db: Session, key: str, decision: Literal["ALLOW", "BLOCK"], category: Category | None
) -> ReviewDecisionResponse:
    """Aplică decizia recenzentului pe domeniul `key` (deja normalizat cu verdict_key)."""
    if decision == "ALLOW":
        if onjn_match(db, key) is not None:
            raise ReviewConflict(ONJN_CONFLICT)
        chosen, status = Category.NONE, AppealStatus.ACCEPTED
    else:
        chosen, status = _block_category(db, key, category), AppealStatus.REJECTED
    _save_review(db, key, chosen, 1.0)
    closed = _close_appeals(db, key, status)
    db.flush()
    action = policy.decide(chosen, 1.0)
    return ReviewDecisionResponse(
        domain=key,
        action=action,
        category=chosen if action != ShieldAction.ALLOW else Category.NONE,
        source=VerdictSource.REVIEW,
        appeals_closed=closed,
        lists_version=lists_version(db),
    )


# ------------------------------------------------------------------ statisticile


def _counts(rows: dict[str, int]) -> ReviewStatsCounts:
    total = sum(rows.values())
    accepted = rows.get(AppealStatus.ACCEPTED.value, 0)
    return ReviewStatsCounts(
        total=total,
        accepted=accepted,
        rejected=rows.get(AppealStatus.REJECTED.value, 0),
        open=rows.get(AppealStatus.OPEN.value, 0),
        accepted_pct=round(accepted * 100 / total, 1) if total else None,
    )


def review_stats(db: Session) -> ReviewStatsResponse:
    """Contestațiile minorilor și verificările automate, numărate pe stare (fără domenii)."""
    is_auto = DomainAppeal.reason == AUTO_REVIEW_REASON
    rows = db.execute(
        select(is_auto, DomainAppeal.status, func.count()).group_by(is_auto, DomainAppeal.status)
    ).all()
    appeals: dict[str, int] = {}
    auto: dict[str, int] = {}
    for automatic, status, count in rows:
        target = auto if automatic else appeals
        target[status] = target.get(status, 0) + count
    return ReviewStatsResponse(appeals=_counts(appeals), auto_reviews=_counts(auto))
