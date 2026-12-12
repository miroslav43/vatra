"""Agentul Legătură: sugestia mea și cele trei răspunsuri la ea.

Principiul 5: toate rutele sunt sub `/me/` și lucrează doar cu sugestia celui care întreabă;
nu există nicio rută prin care altcineva din familie să vadă sugestia sau răspunsul la ea.
Fără notificare (principiul 9).

- `GET /me/suggestion` → `{suggestion: null | {...}}`;
- `POST /me/suggestion/{id}/done` („Am sunat”) → contactul se înregistrează;
- `POST /me/suggestion/{id}/notify` („Anunță-l că vrei să vorbiți”) → PROPOSAL CALL_ME prin
  `gate.propose_call`, idempotent (signal_id = "sig_" + id-ul sugestiei); 409 dacă poarta respinge;
- `POST /me/suggestion/{id}/dismiss` („Sar peste”) → nicio urmare.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Path, status
from sqlalchemy.orm import Session

from app import gate
from app.api.auth import current_member
from app.contracts import GateDecision
from app.contracts_connection import SuggestionActionResponse, SuggestionResponse, SuggestionState
from app.db import Member, get_db, utcnow
from app.family import suggestions
from app.family.errors import FamilyError
from app.family.records import signal_id_for

router = APIRouter(tags=["suggestion"])

_SUGGESTION_ID = Path(pattern=r"^[A-Za-z0-9_-]{1,64}$")
_DISMISSED = "Ai sărit peste această sugestie. Poți suna oricând din „Oamenii mei de sprijin”."
_NOT_SENT = "Nu am putut trimite propunerea: legătura cu această persoană nu mai e activă."


@router.get("/me/suggestion", response_model=SuggestionResponse)
def get_suggestion(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> SuggestionResponse:
    suggestion = suggestions.current_suggestion(db, member, utcnow())
    db.commit()
    return SuggestionResponse(suggestion=suggestion)


@router.post("/me/suggestion/{suggestion_id}/done", response_model=SuggestionActionResponse)
def post_done(
    suggestion_id: str = _SUGGESTION_ID,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> SuggestionActionResponse:
    try:
        state = suggestions.mark_done(db, member, suggestion_id, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return SuggestionActionResponse(state=state)


@router.post("/me/suggestion/{suggestion_id}/notify", response_model=SuggestionActionResponse)
def post_notify(
    suggestion_id: str = _SUGGESTION_ID,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> SuggestionActionResponse:
    try:
        suggestion = suggestions.own_suggestion(db, member, suggestion_id)
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    if suggestion.state == SuggestionState.DISMISSED.value:
        db.rollback()
        raise HTTPException(status.HTTP_409_CONFLICT, _DISMISSED)
    result = gate.propose_call(db, member.id, suggestion.candidate_id, signal_id=signal_id_for(suggestion.id))
    if not result.allowed:
        db.commit()  # respingerea rămâne în jurnal; sugestia rămâne deschisă
        raise HTTPException(status.HTTP_409_CONFLICT, _NOT_SENT)
    if suggestion.state == SuggestionState.OPEN.value:
        suggestions.close(suggestion, SuggestionState.DONE, utcnow())
    db.commit()
    return SuggestionActionResponse(state=SuggestionState.DONE, decision=GateDecision.ALLOW)


@router.post("/me/suggestion/{suggestion_id}/dismiss", response_model=SuggestionActionResponse)
def post_dismiss(
    suggestion_id: str = _SUGGESTION_ID,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> SuggestionActionResponse:
    try:
        state = suggestions.dismiss(db, member, suggestion_id, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return SuggestionActionResponse(state=state)
