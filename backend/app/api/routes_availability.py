"""„Când pot fi anunțat”: fusul meu orar și orele mele de liniște (`/me/availability`).

Fiecare om își scrie doar setarea lui (principiul 5). Orele de liniște nu opresc nimic: cererile
de ajutor ajung întâi la cei disponibili, „Ajutor acum” ajunge oricând la toți, iar notificarea
unui semnal care nu e urgent (starea scutului) așteaptă sfârșitul orelor de liniște.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.api.auth import current_member
from app.contracts_availability import AvailabilityOut, AvailabilityUpdate
from app.db import Member, get_db, utcnow
from app.family.availability_store import get_availability, set_availability
from app.family.errors import FamilyError

router = APIRouter(tags=["me"])


@router.get("/me/availability", response_model=AvailabilityOut)
def read_availability(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> AvailabilityOut:
    """Setarea mea; nesetată (`configured=false`): fusul familiei, fără ore de liniște."""
    return get_availability(db, member, utcnow())


@router.put("/me/availability", response_model=AvailabilityOut)
def write_availability(
    body: AvailabilityUpdate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> AvailabilityOut:
    """Fus IANA valid; orele `HH:MM` ambele sau niciuna (422 cu mesaj în română altfel)."""
    try:
        result = set_availability(db, member, body, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result
