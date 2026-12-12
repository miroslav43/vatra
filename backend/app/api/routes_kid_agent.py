"""Agentul familiei, pentru tutori: cele două profiluri, limitele și jurnalul (docs/plans/WP-K1-agent.md).

Copilul nu are nicio rută aici: află doar răspunsul la cererea lui și, la treapta 3, profilul făcut de AI.
"""

from __future__ import annotations

from collections.abc import Callable
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.contracts import OkResponse
from app.contracts_agent import (
    AgentActionsOut,
    AgentSettingsOut,
    AgentSettingsUpdate,
    KidProfilesOut,
    ParentProfile,
)
from app.db import get_db, utcnow
from app.family.errors import FamilyError
from app.kids.access import KidAccess, guardian_access
from app.kids.agent import actions, compare, profiles, settings
from app.kids.youtube import YoutubeError

router = APIRouter(prefix="/kids/{kid_id}", tags=["kids"])

T = TypeVar("T")


def _run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit; o eroare a regulilor devine HTTPException, cu rollback."""
    try:
        result = action()
    except (FamilyError, YoutubeError) as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


@router.get("/profiles", response_model=KidProfilesOut)
def get_profiles(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> KidProfilesOut:
    return _run(db, lambda: profiles.profiles_out(db, access))


@router.put("/parent-profile", response_model=KidProfilesOut)
def put_parent_profile(
    body: ParentProfile, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> KidProfilesOut:
    """Salvează întâi, apoi compară: dacă modelul nu răspunde, profilul rămâne salvat."""
    _run(db, lambda: profiles.save_parent(db, access, body, utcnow()))
    compare.refresh(db, access.kid.id)
    return _run(db, lambda: profiles.profiles_out(db, access))


@router.get("/agent", response_model=AgentSettingsOut)
def get_agent(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> AgentSettingsOut:
    return _run(db, lambda: settings.settings_out(db, access))


@router.put("/agent", response_model=AgentSettingsOut)
def put_agent(
    body: AgentSettingsUpdate, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> AgentSettingsOut:
    """409 la pornire fără profilul scris de părinte."""
    _run(db, lambda: settings.update(db, access, body, utcnow()))
    return _run(db, lambda: settings.settings_out(db, access))


@router.get("/agent/actions", response_model=AgentActionsOut)
def get_actions(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> AgentActionsOut:
    return _run(db, lambda: actions.list_actions(db, access.kid.id, utcnow()))


@router.post("/agent/actions/seen", response_model=OkResponse)
def actions_seen(
    body: EmptyRequest | None = None,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    _run(db, lambda: actions.mark_seen(db, access.kid.id, utcnow()))
    return OkResponse()


@router.post("/agent/actions/{action_id}/undo", response_model=OkResponse)
def undo_action(
    action_id: str,
    body: EmptyRequest | None = None,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Starea veche revine, iar agentul nu se mai atinge de ținta aceea; 409 dacă nu mai e în vigoare."""
    _run(db, lambda: actions.undo(db, access, action_id, utcnow()))
    return OkResponse()
