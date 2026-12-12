"""Inbox-ul omului de sprijin și incidentele: citire, preluare, închidere.

Accesul se verifică din nou la fiecare citire (regula 9, `family/access.py`): un destinatar
al cărui consimțământ a fost revocat nu mai vede cererea în inbox și primește 403 pe
`GET /incidents/{id}`. Cine n-a avut legătură cu cererea primește 404.
"""

from __future__ import annotations

from collections.abc import Callable
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.api.auth import current_member
from app.contracts import IncidentOut, IncidentState, InboxItem, StateResponse
from app.db import Member, get_db, utcnow
from app.family.errors import FamilyError
from app.family.inbox import build_inbox
from app.family.incidents import accept_incident as accept_rows
from app.family.incidents import close_incident as close_rows
from app.family.incidents import incident_view

router = APIRouter(tags=["incidents"])


@router.get("/inbox", response_model=list[InboxItem])
def get_inbox(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[InboxItem]:
    """Cererile pentru mine (fără conținut) și, pentru adulți, starea scutului; marchează DELIVERED."""
    items = build_inbox(db, member, utcnow())
    db.commit()
    return items


@router.get("/incidents/{incident_id}", response_model=IncidentOut)
def get_incident(
    incident_id: str,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> IncidentOut:
    try:
        return incident_view(db, incident_id, member, utcnow())
    except FamilyError as exc:
        raise HTTPException(exc.http_status, exc.message) from None


@router.post("/incidents/{incident_id}/accept", response_model=StateResponse)
def accept_incident(
    incident_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> StateResponse:
    """Omul de sprijin preia cererea: ACCEPTED, livrarea lui ACKNOWLEDGED, escaladarea anulată."""
    return _transition(db, accept_rows, incident_id, member)


@router.post("/incidents/{incident_id}/close", response_model=StateResponse)
def close_incident(
    incident_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> StateResponse:
    """Omul de sprijin sau cel sprijinit închide cererea (CLOSED)."""
    return _transition(db, close_rows, incident_id, member)


def _transition(
    db: Session,
    action: Callable[[Session, str, Member, datetime], IncidentState],
    incident_id: str,
    member: Member,
) -> StateResponse:
    try:
        state = action(db, incident_id, member, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return StateResponse(state=state)
