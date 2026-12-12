"""Candidații lui Vatra Coordonator, dați de reguli: oamenii de sprijin pentru care poarta spune ALLOW.

Pentru un HELP_REQUEST, destinatarul vine din consimțământul din semnal (`grant_id`), deci
fiecare candidat are semnalul lui, cu consimțământul lui valid, evaluat de aceeași funcție
pură `evaluate` (legătură activă, consimțământ valid, `auto_send` dacă e cazul). Coordonatorul
alege doar dintre aceștia; semnalul ales trece apoi oricum prin `submit` (sau, la escaladare,
își folosește evaluarea de aici).

Alegerea modelului poate dura până la COORDINATOR_TIMEOUT_S, timp în care titularul își poate
revoca un consimțământ. De aceea `confirm_choice` blochează (FOR UPDATE) consimțământul celui
ales, recitește contextul și reevaluează cu ora de acum; dacă nu mai e ALLOW, alege după regulă
dintre cei încă permiși, fără un al doilea apel de model. Blocarea ține până la commit, deci o
revocare simultană fie e văzută aici, fie așteaptă și găsește livrarea nouă (pe care o anulează).
Ordinea blocărilor: consimțământul, apoi rânduri noi (livrări, outbox); revocarea blochează
consimțământul, apoi Outbox și Delivery, deci nu apare un blocaj reciproc.
"""

from __future__ import annotations

import logging
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts import GateDecision, SignalType
from app.db import ConsentGrant, utcnow
from app.family.availability_store import order_by_availability
from app.family.coordinator import choose_helper
from app.gate.context import GateContext, GrantInfo, load_context
from app.gate.evaluate import Evaluation, evaluate

SignalFor = Callable[[GrantInfo], Mapping[str, Any]]
log = logging.getLogger("vatra.gate")


@dataclass(frozen=True)
class Candidate:
    grant: GrantInfo
    evaluation: Evaluation


@dataclass(frozen=True)
class Confirmed:
    helper_id: str
    candidate: Candidate
    now: datetime  # ora reevaluării (pentru jurnal și livrări)


def active_grant(ctx: GateContext, helper_id: str, now: datetime) -> GrantInfo | None:
    """Primul consimțământ HELP_REQUEST valid al titularului pentru acest om de sprijin."""
    grants = ctx.grants_for(helper_id, SignalType.HELP_REQUEST.value)
    return next((grant for grant in grants if grant.active_at(now)), None)


def allowed_candidates(
    ctx: GateContext,
    signal_for: SignalFor,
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


def confirm_choice(
    db: Session,
    subject_id: str,
    chosen: str,
    signal_for: SignalFor,
    *,
    auto: bool,
    exclude: frozenset[str] = frozenset(),
) -> Confirmed | None:
    """Reconfirmă alegerea după coordonator: blocare, date proaspete, reevaluare; altfel regula."""
    tried = set(exclude)
    helper_id = chosen
    while True:
        _lock_grants(db, subject_id, helper_id)
        now = utcnow()
        ctx = load_context(db, subject_id)
        candidate = _evaluate_one(ctx, helper_id, signal_for, now, auto)
        if candidate is not None:
            if helper_id != chosen:
                log.info("gate.coordinator_recheck chosen=%s now=%s by=rules", chosen, helper_id)
            return Confirmed(helper_id=helper_id, candidate=candidate, now=now)
        tried.add(helper_id)
        allowed = allowed_candidates(ctx, signal_for, now, auto=auto, exclude=frozenset(tried))
        if not allowed:
            log.info("gate.coordinator_recheck chosen=%s now=none", chosen)
            return None
        # fără model: regula, primul disponibil acum (apoi după prioritate)
        helper_id = choose_helper(order_by_availability(db, tuple(allowed), now))


def _evaluate_one(
    ctx: GateContext, helper_id: str, signal_for: SignalFor, now: datetime, auto: bool
) -> Candidate | None:
    if helper_id not in ctx.helpers:
        return None
    grant = active_grant(ctx, helper_id, now)
    if grant is None:
        return None
    evaluation = evaluate(signal_for(grant), ctx, now, auto=auto)
    return Candidate(grant, evaluation) if evaluation.decision is GateDecision.ALLOW else None


def _lock_grants(db: Session, owner_id: str, recipient_id: str) -> None:
    """FOR UPDATE pe consimțămintele HELP_REQUEST titular → destinatar; `populate_existing`
    reîncarcă obiectele deja din sesiune, ca `load_context` să vadă revocarea, nu copia veche."""
    db.execute(
        select(ConsentGrant)
        .where(
            ConsentGrant.owner_id == owner_id,
            ConsentGrant.recipient_id == recipient_id,
            ConsentGrant.signal_type == SignalType.HELP_REQUEST.value,
        )
        .order_by(ConsentGrant.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalars().all()
