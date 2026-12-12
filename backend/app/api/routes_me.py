"""Ce pleacă despre mine: consimțămintele și jurnalul de transparență (WP-A2)."""

from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import not_implemented
from app.api.auth import current_member
from app.contracts import ConsentOut, ConsentUpdate, JournalEntryOut
from app.db import Member, get_db

router = APIRouter(tags=["me"])


@router.get("/me/consents", response_model=list[ConsentOut])
def list_consents(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[ConsentOut]:
    raise not_implemented("WP-A2")


@router.put("/me/consents", response_model=ConsentOut)
def update_consent(
    body: ConsentUpdate,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ConsentOut:
    raise not_implemented("WP-A2")


@router.get("/me/journal", response_model=list[JournalEntryOut])
def get_journal(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[JournalEntryOut]:
    raise not_implemented("WP-A2")
