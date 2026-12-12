"""„Ajutor acum” și „Cere ajutor”: `POST /companion/help`, idempotentă prin `request_id` (WP-A1)."""

from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import not_implemented
from app.api.auth import current_member
from app.contracts import HelpRequest, HelpResponse
from app.db import Member, get_db

router = APIRouter(tags=["help"])


@router.post("/companion/help", response_model=HelpResponse)
def request_help(
    body: HelpRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> HelpResponse:
    raise not_implemented("WP-A1")
