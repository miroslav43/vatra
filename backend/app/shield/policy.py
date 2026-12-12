"""Regula scutului: din categorie și încredere iese acțiunea. Codul decide, nu modelul.

- categoriile din MINOR_BLOCKED_CATEGORIES (gambling, adult) cu încredere ≥ CONTENT_BLOCK → BLOCK;
- aceleași categorii cu încredere între CONTENT_WARN și CONTENT_BLOCK → WARN (coada de verificare);
- orice altceva → ALLOW (celelalte categorii sunt în afara hackathonului).

Listele statice au încrederea 1,0, deci trec prin aceeași regulă. Același prag decide și
ce intră în lista dinamică (`lists.py`), ca telefonul și serverul să spună același lucru.
"""

from __future__ import annotations

from dataclasses import dataclass

from app.companions.thresholds import CONTENT_BLOCK, CONTENT_WARN
from app.contracts import (
    MINOR_BLOCKED_CATEGORIES,
    Category,
    ClassifyResponse,
    ShieldAction,
    VerdictSource,
)


@dataclass(frozen=True)
class Verdict:
    """Ce întoarce `classify`, fără domeniu (acesta vine din cerere)."""

    action: ShieldAction
    category: Category
    source: VerdictSource | None


def decide(category: Category, confidence: float) -> ShieldAction:
    if category not in MINOR_BLOCKED_CATEGORIES:
        return ShieldAction.ALLOW
    if confidence >= CONTENT_BLOCK:
        return ShieldAction.BLOCK
    if confidence >= CONTENT_WARN:
        return ShieldAction.WARN
    return ShieldAction.ALLOW


def is_blocking(category: Category, confidence: float) -> bool:
    return decide(category, confidence) == ShieldAction.BLOCK


def verdict(category: Category, confidence: float, source: VerdictSource | None) -> Verdict:
    """La ALLOW categoria răspunsului este mereu `none`, ca telefonul să nu afișeze nimic."""
    action = decide(category, confidence)
    shown = category if action != ShieldAction.ALLOW else Category.NONE
    return Verdict(action=action, category=shown, source=source)


def default_verdict() -> Verdict:
    """Regula implicită pentru un domeniu fără verdict și fără dovezi: permis."""
    return Verdict(action=ShieldAction.ALLOW, category=Category.NONE, source=None)


def parse_category(value: str) -> Category | None:
    try:
        return Category(value)
    except ValueError:
        return None


def parse_source(value: str) -> VerdictSource | None:
    try:
        return VerdictSource(value)
    except ValueError:
        return None


def to_response(domain: str, result: Verdict) -> ClassifyResponse:
    return ClassifyResponse(
        domain=domain, action=result.action, category=result.category, source=result.source
    )
