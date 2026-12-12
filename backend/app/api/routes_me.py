"""Ce pleacă despre mine: familia, oamenii mei de sprijin, consimțămintele și jurnalul.

Principiul 5: fiecare om își alege SINGUR oamenii de sprijin (`PUT /me/helpers`) și ce semnale
pleacă despre el (`POST`/`PUT /me/consents`); nicio rută de aici nu scrie în numele altcuiva.
`PUT /me/consents` comută `auto_send` sau revocă; orice schimbare crește versiunea.
Revocarea anulează livrările încă nevăzute ale acelui consimțământ (vezi `family/consents.py`).
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.api.auth import current_member
from app.contracts import (
    ConsentCreate,
    ConsentOut,
    ConsentUpdate,
    HelpersUpdate,
    JournalEntryOut,
    MyFamilyResponse,
    PersonRef,
)
from app.contracts_availability import MyFamilyWithTimes
from app.db import Member, get_db, utcnow
from app.family.consents import create_consent as create_consent_row
from app.family.consents import list_consents as list_consent_rows
from app.family.consents import update_consent as update_consent_rows
from app.family.errors import FamilyError
from app.family.journal import list_entries
from app.family.support import my_family, set_helpers
from app.kids.devices import without_phone

router = APIRouter(tags=["me"])


@router.get("/me/family", response_model=MyFamilyWithTimes)
def get_family(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> MyFamilyResponse:
    """Doar familia mea: numele, fusul orar, membrii și legăturile mele active.

    Oamenii mei de sprijin au în plus `local_time` și `quiet_now`, iar membrii `has_phone` (adăugări compatibile)."""
    try:
        family = my_family(db, member)
    except FamilyError as exc:
        raise HTTPException(exc.http_status, exc.message) from None
    no_phone = without_phone(db, member.family_id)
    members = [item.model_copy(update={"has_phone": item.id not in no_phone}) for item in family.members]
    return family.model_copy(update={"members": members})


@router.put("/me/helpers", response_model=list[PersonRef])
def put_helpers(
    body: HelpersUpdate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[PersonRef]:
    """Oamenii mei de sprijin, în ordinea priorității; cine iese din listă își pierde acordurile."""
    try:
        helpers = set_helpers(db, member, body.helper_ids, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return helpers


@router.get("/me/consents", response_model=list[ConsentOut])
def list_consents(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[ConsentOut]:
    return list_consent_rows(db, member.id)


@router.post("/me/consents", response_model=ConsentOut, status_code=status.HTTP_201_CREATED)
def create_consent(
    body: ConsentCreate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ConsentOut:
    """Acord nou, cu mine titular, doar către un om de sprijin activ al meu (409 altfel)."""
    try:
        consent = create_consent_row(db, member, body, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return consent


@router.put("/me/consents", response_model=ConsentOut)
def update_consent(
    body: ConsentUpdate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ConsentOut:
    try:
        consent = update_consent_rows(db, member, body, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return consent


@router.get("/me/journal", response_model=list[JournalEntryOut])
def get_journal(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[JournalEntryOut]:
    """Jurnalul meu, cele mai noi primele: destinatar, câmpuri (doar nume), decizie, motiv."""
    return list_entries(db, member.id)
