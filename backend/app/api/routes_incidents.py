"""Inbox-ul omului de sprijin și incidentele: citire, preluare, închidere (WP-A1; accesul, WP-A2)."""

from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import EmptyRequest, not_implemented
from app.api.auth import current_member
from app.contracts import IncidentOut, InboxItem, StateResponse
from app.db import Member, get_db

router = APIRouter(tags=["incidents"])


@router.get("/inbox", response_model=list[InboxItem])
def get_inbox(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[InboxItem]:
    raise not_implemented("WP-A1")


@router.get("/incidents/{incident_id}", response_model=IncidentOut)
def get_incident(
    incident_id: str,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> IncidentOut:
    raise not_implemented("WP-A1")


@router.post("/incidents/{incident_id}/accept", response_model=StateResponse)
def accept_incident(
    incident_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> StateResponse:
    raise not_implemented("WP-A1")


@router.post("/incidents/{incident_id}/close", response_model=StateResponse)
def close_incident(
    incident_id: str,
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> StateResponse:
    raise not_implemented("WP-A1")
