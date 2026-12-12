"""Sugestia Legăturii (`GET /me/suggestion`): „N-ați mai vorbit de ceva vreme. Vrei să-l suni pe X?”

Principiul 5: sugestia o vede DOAR omul însuși. Nu există nicio rută prin care altcineva din
familie să o citească, iar „Sar peste” nu lasă nicio urmare: nimeni nu află nimic, doar nu mai
întrebăm `ISOLATION_DAYS` zile. Fără notificare (principiul 9).

Când apare: omul are cel puțin o legătură activă (în oricare sens, în aceeași familie) și
ultimul contact cu TOȚI cei legați e mai vechi de `ISOLATION_DAYS` zile (fără contact
înregistrat: de când s-au alăturat amândoi familiei). Nu apare dacă omul a închis o sugestie
(„Sar peste” sau „Am sunat” / „Anunță-l”) în ultimele `ISOLATION_DAYS` zile.

Cel mult o sugestie deschisă pe om; se refolosește cât timp e încă valabilă. Funcțiile nu fac
commit și nu importă din `gate/` (ruta trimite PROPOSAL prin poartă).
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import delete, exists, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.config import settings
from app.contracts import Role
from app.contracts_connection import SuggestionOut, SuggestionState
from app.db import Member, SupportLink, new_id
from app.db_connection import Suggestion
from app.family import errors
from app.family.connection import ConnectionCandidate, days_between, pick_candidate
from app.family.contacts import last_contacts, touch_contact

log = logging.getLogger(__name__)

_NOT_FOUND = "Nu am găsit această sugestie."
_CLOSED = "Această sugestie a fost deja închisă."
# Cei pe care omul îi sprijină vin după oamenii lui de sprijin (prioritatea legăturii).
_SUPPORTED_PRIORITY_OFFSET = 100


def current_suggestion(db: Session, member: Member, now: datetime) -> SuggestionOut | None:
    candidates = linked_candidates(db, member, now)
    cutoff = now - timedelta(days=settings.isolation_days)
    isolated = bool(candidates) and all(c.last_at <= cutoff for c in candidates.values())
    current = db.scalar(
        select(Suggestion).where(Suggestion.member_id == member.id, Suggestion.state == SuggestionState.OPEN.value)
    )
    if current is not None:
        if isolated and current.candidate_id in candidates:
            return _out(current, candidates[current.candidate_id])
        db.execute(delete(Suggestion).where(Suggestion.id == current.id))  # nu mai e cazul: dispare
    if not isolated or _recently_closed(db, member.id, cutoff):
        return None
    chosen = pick_candidate(db, member.id, tuple(candidates.values()), now)
    return _create(db, member, chosen, candidates, now)


def own_suggestion(db: Session, member: Member, suggestion_id: str) -> Suggestion:
    """Sugestia omului, blocată. A altcuiva sau inexistentă: 404 (nu aflăm nici că există)."""
    suggestion = db.scalar(
        select(Suggestion)
        .where(Suggestion.id == suggestion_id, Suggestion.member_id == member.id)
        .with_for_update()
    )
    if suggestion is None:
        raise errors.not_found(_NOT_FOUND)
    return suggestion


def mark_done(db: Session, member: Member, suggestion_id: str, now: datetime) -> SuggestionState:
    """„Am sunat”: contactul cu cel sugerat se înregistrează. Repetat, nu schimbă nimic."""
    suggestion = own_suggestion(db, member, suggestion_id)
    if suggestion.state == SuggestionState.DISMISSED.value:
        raise errors.conflict(_CLOSED)
    if suggestion.state == SuggestionState.OPEN.value:
        close(suggestion, SuggestionState.DONE, now)
        touch_contact(db, member.id, suggestion.candidate_id, now)
    return SuggestionState(suggestion.state)


def dismiss(db: Session, member: Member, suggestion_id: str, now: datetime) -> SuggestionState:
    """„Sar peste”: nicio urmare. Doar nu mai întrebăm ISOLATION_DAYS zile."""
    suggestion = own_suggestion(db, member, suggestion_id)
    if suggestion.state == SuggestionState.OPEN.value:
        close(suggestion, SuggestionState.DISMISSED, now)
    return SuggestionState(suggestion.state)


def close(suggestion: Suggestion, state: SuggestionState, now: datetime) -> None:
    suggestion.state = state.value
    suggestion.closed_at = now
    log.info("suggestion.closed suggestion_id=%s state=%s", suggestion.id, state.value)


def linked_candidates(db: Session, member: Member, now: datetime) -> dict[str, ConnectionCandidate]:
    """Cei legați de om prin `support_links` activ, în oricare sens, din aceeași familie."""
    priorities: dict[str, int] = {}
    for helper_id, priority in db.execute(
        select(SupportLink.helper_id, SupportLink.priority).where(
            SupportLink.supported_id == member.id, SupportLink.active.is_(True)
        )
    ):
        priorities[helper_id] = priority
    for supported_id, priority in db.execute(
        select(SupportLink.supported_id, SupportLink.priority).where(
            SupportLink.helper_id == member.id, SupportLink.active.is_(True)
        )
    ):
        priorities.setdefault(supported_id, _SUPPORTED_PRIORITY_OFFSET + priority)
    priorities.pop(member.id, None)
    if not priorities:
        return {}
    people = db.scalars(
        select(Member).where(Member.id.in_(tuple(priorities)), Member.family_id == member.family_id)
    )
    contacts = last_contacts(db, member.id, priorities)
    candidates: dict[str, ConnectionCandidate] = {}
    for person in people:
        last = contacts.get(person.id) or _baseline(member, person)
        candidates[person.id] = ConnectionCandidate(
            id=person.id,
            display_name=person.display_name,
            role=Role(person.role).value,
            priority=priorities[person.id],
            days_since_contact=days_between(last, now),
            last_at=last,
        )
    return candidates


def _baseline(member: Member, other: Member) -> datetime:
    """Fără contact înregistrat: de când s-au alăturat amândoi familiei (legătura nu are dată)."""
    return max(member.created_at, other.created_at)


def _recently_closed(db: Session, member_id: str, cutoff: datetime) -> bool:
    return bool(
        db.scalar(
            select(
                exists().where(
                    Suggestion.member_id == member_id,
                    Suggestion.state != SuggestionState.OPEN.value,
                    Suggestion.closed_at > cutoff,
                )
            )
        )
    )


def _create(
    db: Session,
    member: Member,
    chosen: ConnectionCandidate,
    candidates: dict[str, ConnectionCandidate],
    now: datetime,
) -> SuggestionOut | None:
    suggestion = Suggestion(
        id=new_id("sug"),
        member_id=member.id,
        candidate_id=chosen.id,
        state=SuggestionState.OPEN.value,
        created_at=now,
    )
    try:
        with db.begin_nested():
            db.add(suggestion)
    except IntegrityError:
        # o cerere paralelă a creat-o între timp: o folosim pe aceea
        existing = db.scalar(
            select(Suggestion).where(
                Suggestion.member_id == member.id, Suggestion.state == SuggestionState.OPEN.value
            )
        )
        return _out(existing, candidates[existing.candidate_id]) if existing and existing.candidate_id in candidates else None
    log.info("suggestion.created suggestion_id=%s member_id=%s candidate_id=%s", suggestion.id, member.id, chosen.id)
    return _out(suggestion, chosen)


def _out(suggestion: Suggestion, candidate: ConnectionCandidate) -> SuggestionOut:
    return SuggestionOut(
        suggestion_id=suggestion.id,
        candidate_id=candidate.id,
        candidate_name=candidate.display_name,
        candidate_role=Role(candidate.role),
        created_at=suggestion.created_at,
    )
