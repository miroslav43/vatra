"""Semnalele PROPOSAL și ALL_GOOD în zona familiei: scrierea, cardul și „Am vorbit”.

- `record_connection_signal`: după ALLOW, în aceeași tranzacție: `signals` + `signal_details` +
  câte o livrare PENDING. PROPOSAL are notificare generică („Cineva din familie vrea să vorbiți”,
  fără nume); ALL_GOOD NU are notificare (principiul 9: se vede doar în inbox).
- `signal_card`: un card recitit cu verificarea accesului (regula 9): 404 pentru cine n-a primit
  semnalul, 403 pentru cine a pierdut accesul (legătura scoasă, acordul ALL_GOOD revocat).
- `confirm_talked`: „Am vorbit” pe o propunere: livrarea trece în ACKNOWLEDGED, iar contactul
  dintre cei doi se înregistrează (`family_contacts`).
- `cancel_on_unlink`: o legătură scoasă (`set_helpers`) trece pe FAILED livrările PROPOSAL,
  văzute sau nu (push-ul PENDING → CANCELLED), ca la HELP_NOW: readăugat, omul nu redeschide
  propunerile vechi. Propunerile omului scos către titular cad doar dacă nu mai rămâne nicio
  legătură activă în celălalt sens. ALL_GOOD-urile titularului către cel scos cad la fel
  (acordul lui e revocat oricum de `revoke_grants_to`).
- `push_still_allowed`: worker-ul reverifică dreptul înainte de push-ul unei propuneri.

Funcțiile nu fac commit. Nu importă nimic din `companions/` sau din `gate/`.
"""

from __future__ import annotations

import logging
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import DeliveryStatus, ProposalKind, SignalType
from app.contracts_signals import SignalCardOut
from app.db import Delivery, Member, Signal, SupportLink
from app.db_connection import SignalDetail
from app.family import errors
from app.family.access import Access, signal_access
from app.family.contacts import touch_contact
from app.family.deliveries import (
    add_deliveries,
    cancel_unseen,
    insert_signal,
    live_recipients,
    signal_delivery_status,
)
from app.family.records import DeliveredSignal, SignalRecord

log = logging.getLogger(__name__)

CARD_TYPES: tuple[str, ...] = (SignalType.PROPOSAL.value, SignalType.ALL_GOOD.value)
_NOT_FOUND = "Nu am găsit acest mesaj sau nu ți-a fost trimis."
_ACCESS_LOST = "Nu mai ai acces la acest mesaj: legătura sau acordul a fost oprit."
_ONLY_RECIPIENT = "Doar cel care a primit propunerea poate spune că ați vorbit."
_NOT_A_PROPOSAL = "„Am vorbit” se poate apăsa doar pe o propunere de apel."


def record_connection_signal(
    db: Session, record: SignalRecord, recipients: Sequence[str], now: datetime
) -> DeliveredSignal:
    """PROPOSAL / ALL_GOOD permis: semnalul, câmpurile lui din `signal_details` și livrările."""
    details = record.details_row()
    if details is None:
        raise ValueError("record_connection_signal primește doar PROPOSAL sau ALL_GOOD")
    if not insert_signal(db, record):
        return DeliveredSignal(record.signal_id, created=False, recipients=live_recipients(db, record.signal_id))
    db.execute(insert(SignalDetail).values(**details).on_conflict_do_nothing())
    add_deliveries(
        db,
        signal_id=record.signal_id,
        signal_type=record.type,
        request_id=record.signal_id,
        recipients=recipients,
        now=now,
        push=record.type == SignalType.PROPOSAL.value,
    )
    return DeliveredSignal(record.signal_id, created=True, recipients=tuple(recipients))


def card_out(signal: Signal, detail: SignalDetail | None, subject_name: str, status: DeliveryStatus | None) -> SignalCardOut:
    return SignalCardOut(
        signal_id=signal.signal_id,
        kind=SignalType(signal.type),
        subject_id=signal.subject_id,
        subject_name=subject_name,
        proposal_kind=ProposalKind(detail.kind) if detail and detail.kind else None,
        period_days=detail.period_days if detail else None,
        messages_checked=detail.messages_checked if detail else None,
        warnings=detail.warnings if detail else None,
        help_requests=detail.help_requests if detail else None,
        delivery_status=status,
        created_at=signal.created_at,
    )


def signal_card(db: Session, signal_id: str, member: Member, now: datetime) -> SignalCardOut:
    """Cardul pentru titular sau pentru un destinatar care are încă acces."""
    signal = _card_signal(db, signal_id)
    access = signal_access(db, signal, member, now)
    if access is Access.NONE:
        raise errors.not_found(_NOT_FOUND)
    if access is Access.LOST:
        raise errors.forbidden(_ACCESS_LOST)
    subject = db.get(Member, signal.subject_id)
    status = (
        signal_delivery_status(db, signal_id)
        if access is Access.OWNER
        else db.scalar(select(Delivery.status).where(Delivery.signal_id == signal_id, Delivery.recipient_id == member.id))
    )
    return card_out(
        signal,
        db.get(SignalDetail, signal_id),
        subject.display_name if subject else "",
        DeliveryStatus(status) if status else None,
    )


def confirm_talked(db: Session, signal_id: str, member: Member, now: datetime) -> DeliveryStatus:
    """„Am vorbit”: ACKNOWLEDGED și contactul înregistrat. Repetat, întoarce tot ACKNOWLEDGED."""
    signal = _card_signal(db, signal_id)
    if signal.type != SignalType.PROPOSAL.value:
        raise errors.invalid(_NOT_A_PROPOSAL)
    access = signal_access(db, signal, member, now)
    if access is Access.NONE:
        raise errors.not_found(_NOT_FOUND)
    if access is Access.OWNER:
        raise errors.forbidden(_ONLY_RECIPIENT)
    if access is Access.LOST:
        raise errors.forbidden(_ACCESS_LOST)
    delivery = db.scalar(
        select(Delivery)
        .where(
            Delivery.signal_id == signal_id,
            Delivery.recipient_id == member.id,
            Delivery.status != DeliveryStatus.FAILED.value,
        )
        .with_for_update()
    )
    if delivery is None:
        raise errors.forbidden(_ACCESS_LOST)
    if delivery.status != DeliveryStatus.ACKNOWLEDGED.value:
        delivery.status = DeliveryStatus.ACKNOWLEDGED.value
        delivery.updated_at = now
        touch_contact(db, member.id, signal.subject_id, now)
        log.info("proposal.talked signal_id=%s recipient_id=%s", signal_id, member.id)
    return DeliveryStatus.ACKNOWLEDGED


def cancel_on_unlink(db: Session, member_id: str, removed: Sequence[str], now: datetime) -> int:
    """`member_id` și-a scos acești oameni de sprijin. Întoarce câte livrări au trecut pe FAILED."""
    removed_ids = tuple(dict.fromkeys(removed))
    if not removed_ids:
        return 0
    failed: list[str] = []
    for signal_type in (SignalType.PROPOSAL.value, SignalType.ALL_GOOD.value):
        failed += cancel_unseen(
            db, subject_id=member_id, signal_type=signal_type, recipient_ids=removed_ids, now=now, include_seen=True
        )
    # Cel scos îl are încă pe titular om de sprijin? Atunci propunerile lui către titular rămân.
    still_linked = set(
        db.scalars(
            select(SupportLink.supported_id).where(
                SupportLink.supported_id.in_(removed_ids),
                SupportLink.helper_id == member_id,
                SupportLink.active.is_(True),
            )
        )
    )
    for other_id in removed_ids:
        if other_id not in still_linked:
            failed += cancel_unseen(
                db,
                subject_id=other_id,
                signal_type=SignalType.PROPOSAL.value,
                recipient_ids=(member_id,),
                now=now,
                include_seen=True,
            )
    return len(failed)


def push_still_allowed(db: Session, delivery: Delivery, now: datetime) -> bool:
    """Worker-ul, înainte de push: o propunere pleacă doar dacă destinatarul o mai poate citi."""
    signal = db.get(Signal, delivery.signal_id)
    if signal is None or signal.type != SignalType.PROPOSAL.value:
        return True
    recipient = db.get(Member, delivery.recipient_id)
    return recipient is not None and signal_access(db, signal, recipient, now) is Access.RECIPIENT


def _card_signal(db: Session, signal_id: str) -> Signal:
    signal = db.get(Signal, signal_id)
    if signal is None or signal.type not in CARD_TYPES:
        raise errors.not_found(_NOT_FOUND)
    return signal
