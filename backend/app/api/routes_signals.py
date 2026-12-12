"""Semnalele „Țintă”: rezumatul săptămânal de pe telefon și cardurile PROPOSAL / ALL_GOOD.

- `POST /companion/all-good`: contoarele locale ale perioadei (doar numere). Pentru fiecare
  destinatar cu acord ALL_GOOD valid se construiește un semnal care trece prin `gate.submit`
  (auto=True). Idempotent pe `request_id`. Fără acord: 200 cu `sent=0`. Fără notificare
  (principiul 9). Modulul nu importă nimic din `companions/`.
- `GET /signals`: doar cardurile PROPOSAL și ALL_GOOD ale celui care cere (aceleași ca în `/inbox`),
  pentru ecranele bunicii și ale minorului. Marchează DELIVERED doar aceste livrări, nu și cererile
  de ajutor (acelea rămân nevăzute până la inbox, ca notificarea lor să plece).
- `GET /signals/{signal_id}`: un card PROPOSAL sau ALL_GOOD, cu accesul verificat la citire
  (404 pentru cine nu l-a primit, 403 pentru cine a pierdut accesul).
- `POST /signals/{signal_id}/talked`: „Am vorbit” pe o propunere (destinatarul): livrarea trece în
  ACKNOWLEDGED, iar contactul se înregistrează pentru agentul Legătură.
"""

from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, HTTPException, Path
from sqlalchemy.orm import Session

from app import gate
from app.api.auth import current_member
from app.contracts import InboxItem
from app.contracts_signals import AllGoodRequest, AllGoodResponse, SignalCardOut, TalkedResponse
from app.db import Member, get_db, utcnow
from app.family.connection_signals import confirm_talked, signal_card
from app.family.deliveries import mark_delivered
from app.family.inbox_connection import connection_items
from app.family.errors import FamilyError

router = APIRouter(tags=["signals"])
log = logging.getLogger("vatra.api.signals")

_SIGNAL_ID = Path(pattern=r"^[A-Za-z0-9_-]{1,80}$")


@router.post("/companion/all-good", response_model=AllGoodResponse)
def post_all_good(
    body: AllGoodRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> AllGoodResponse:
    counts = gate.AllGoodCounts(
        period_days=body.period_days,
        messages_checked=body.messages_checked,
        warnings=body.warnings,
        help_requests=body.help_requests,
    )
    outcome = gate.send_all_good(db, member.id, body.request_id, counts)
    db.commit()
    log.info("all_good.sent member_id=%s sent=%d rejected=%d", member.id, outcome.sent, outcome.rejected)
    return AllGoodResponse(sent=outcome.sent, rejected=outcome.rejected)


@router.get("/signals", response_model=list[InboxItem])
def list_family_signals(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> list[InboxItem]:
    now = utcnow()
    items, delivery_ids = connection_items(db, member, now)
    mark_delivered(db, delivery_ids, now)
    db.commit()
    return sorted(items, key=lambda item: item.created_at, reverse=True)


@router.get("/signals/{signal_id}", response_model=SignalCardOut)
def get_signal(
    signal_id: str = _SIGNAL_ID,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> SignalCardOut:
    try:
        return signal_card(db, signal_id, member, utcnow())
    except FamilyError as exc:
        raise HTTPException(exc.http_status, exc.message) from None


@router.post("/signals/{signal_id}/talked", response_model=TalkedResponse)
def post_talked(
    signal_id: str = _SIGNAL_ID,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> TalkedResponse:
    try:
        status = confirm_talked(db, signal_id, member, utcnow())
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return TalkedResponse(delivery_status=status)
