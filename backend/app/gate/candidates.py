"""Candidații lui Vatra Coordonator, dați de reguli: oamenii de sprijin pentru care poarta spune ALLOW.

Pentru un HELP_REQUEST, destinatarul vine din consimțământul din semnal (`grant_id`), deci
fiecare candidat are semnalul lui, cu consimțământul lui valid, evaluat de aceeași funcție
pură `evaluate` (legătură activă, consimțământ valid, `auto_send` dacă e cazul). Coordonatorul
alege doar dintre aceștia; semnalul ales trece apoi oricum prin `submit` (sau, la escaladare,
își folosește evaluarea de aici).
"""

from __future__ import annotations

from collections.abc import Callable, Mapping
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from app.contracts import GateDecision, SignalType
from app.gate.context import GateContext, GrantInfo
from app.gate.evaluate import Evaluation, evaluate


@dataclass(frozen=True)
class Candidate:
    grant: GrantInfo
    evaluation: Evaluation


def active_grant(ctx: GateContext, helper_id: str, now: datetime) -> GrantInfo | None:
    """Primul consimțământ HELP_REQUEST valid al titularului pentru acest om de sprijin."""
    grants = ctx.grants_for(helper_id, SignalType.HELP_REQUEST.value)
    return next((grant for grant in grants if grant.active_at(now)), None)


def allowed_candidates(
    ctx: GateContext,
    signal_for: Callable[[GrantInfo], Mapping[str, Any]],
    now: datetime,
    *,
    auto: bool,
    exclude: frozenset[str] = frozenset(),
) -> dict[str, Candidate]:
    """Oamenii de sprijin rămași, în ordinea priorității, pentru care poarta spune ALLOW."""
    allowed: dict[str, Candidate] = {}
    for helper_id in ctx.helpers:
        if helper_id in exclude:
            continue
        grant = active_grant(ctx, helper_id, now)
        if grant is None:
            continue
        evaluation = evaluate(signal_for(grant), ctx, now, auto=auto)
        if evaluation.decision is GateDecision.ALLOW:
            allowed[helper_id] = Candidate(grant=grant, evaluation=evaluation)
    return allowed
