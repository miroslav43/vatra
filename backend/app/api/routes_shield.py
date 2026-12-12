"""Scutul dinamic: liste, clasificare, contestații, starea scutului (WP-A3).

`classify` și `appeals` nu salvează și nu loghează identitatea membrului lângă domeniu.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.api import not_implemented
from app.api.auth import current_member
from app.contracts import (
    AppealRequest,
    AppealResponse,
    ClassifyRequest,
    ClassifyResponse,
    DecisionResponse,
    ShieldListsResponse,
    ShieldStatusRequest,
)
from app.db import Member, get_db

router = APIRouter(tags=["shield"])


@router.get("/shield/lists", response_model=ShieldListsResponse)
def get_lists(
    since: int = Query(default=0, ge=0),
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ShieldListsResponse:
    raise not_implemented("WP-A3")


@router.post("/shield/classify", response_model=ClassifyResponse)
def classify_domain(
    body: ClassifyRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> ClassifyResponse:
    raise not_implemented("WP-A3")


@router.post("/shield/appeals", response_model=AppealResponse)
def create_appeal(
    body: AppealRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> AppealResponse:
    raise not_implemented("WP-A3")


@router.post("/shield/status", response_model=DecisionResponse)
def report_shield_status(
    body: ShieldStatusRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> DecisionResponse:
    raise not_implemented("WP-A3")
