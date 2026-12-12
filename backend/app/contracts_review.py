"""Contractele recenziei contestațiilor (`/v1/review/*`), folosite doar de pagina recenzentului.

Nu ajung pe telefon (Android nu cheamă aceste rute). Contestațiile nu au membru: recenzentul vede
domeniul, câte contestații are, motivele scrise și verdictul curent, niciodată cine a întrebat.
"""

from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import model_validator

from app.contracts import (
    MINOR_BLOCKED_CATEGORIES,
    Category,
    Model,
    ShieldAction,
    VerdictSource,
)

ReviewStatusFilter = Literal["OPEN", "ALL"]


class ReviewVerdict(Model):
    """Verdictul care se aplică acum domeniului (poate veni de la un domeniu-părinte)."""

    domain: str  # domeniul verdictului: el însuși sau părintele care îl acoperă
    category: Category
    source: VerdictSource
    confidence: float
    decided_at: datetime
    expires_at: datetime | None
    action: ShieldAction
    lists: list[str]  # listele în care apare `domain` (onjn, gambling_test, adult_test)


class ReviewAppealGroup(Model):
    domain: str
    appeals: int  # câte contestații (deschise, sau toate pentru status=ALL)
    open: int
    first_at: datetime
    last_at: datetime
    reasons: list[str]  # motivele distincte, cele mai noi întâi
    verdict: ReviewVerdict | None
    onjn: bool  # domeniul (sau un părinte) e în lista oficială ONJN: nu se poate debloca aici


class ReviewAppealsResponse(Model):
    status: ReviewStatusFilter
    domains: list[ReviewAppealGroup]
    truncated: bool  # mai sunt domenii decât s-au întors


class ReviewDecisionRequest(Model):
    decision: Literal["ALLOW", "BLOCK"]
    category: Category | None = None

    @model_validator(mode="after")
    def _category_fits(self) -> ReviewDecisionRequest:
        if self.decision == "ALLOW" and self.category not in (None, Category.NONE):
            raise ValueError("La ALLOW categoria lipsește sau e none.")
        if self.decision == "BLOCK" and self.category is not None \
                and self.category not in MINOR_BLOCKED_CATEGORIES:
            raise ValueError("La BLOCK categoria e gambling sau adult.")
        return self


class ReviewDecisionResponse(Model):
    domain: str
    action: ShieldAction
    category: Category
    source: VerdictSource
    appeals_closed: int
    lists_version: int  # noua versiune a listei dinamice (telefoanele o primesc la sincronizare)


class ReviewStatsCounts(Model):
    total: int
    accepted: int
    rejected: int
    open: int
    accepted_pct: float | None  # acceptate din total, în procente; None dacă nu există niciuna


class ReviewStatsResponse(Model):
    appeals: ReviewStatsCounts  # „Cred că e o greșeală” de pe telefonul minorului
    auto_reviews: ReviewStatsCounts  # verdicte WARN puse în coadă de agentul Conținut
