"""Ce pleacă despre mine: consimțămintele și jurnalul de transparență (principiul 10).

`PUT /me/consents` comută `auto_send` sau revocă; orice schimbare crește versiunea.
Revocarea anulează livrările încă nevăzute ale acelui consimțământ (vezi `family/consents.py`).
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.api.auth import current_member
from app.contracts import ConsentOut, ConsentUpdate, JournalEntryOut
from app.db import Member, get_db, utcnow
from app.family.consents import list_consents as list_consent_rows
from app.family.consents import update_consent as update_consent_rows
from app.family.errors import FamilyError
from app.family.journal import list_entries

router = APIRouter(tags=["me"])


@router.get("/me/consents", response_model=list[ConsentOut])
def list_consents(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[ConsentOut]:
    return list_consent_rows(db, member.id)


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
