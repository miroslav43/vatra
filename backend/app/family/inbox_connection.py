"""Cardurile PROPOSAL și ALL_GOOD din `GET /inbox` (coloana „Țintă”).

- PROPOSAL („Maria ar vrea să vorbiți”): cât legătura e activă, până la „Am vorbit” (ACKNOWLEDGED)
  și cel mult `PROPOSAL_VISIBLE_FOR`.
- ALL_GOOD („Săptămâna Mariei: …”): cel mai recent rezumat de la fiecare titular, cât acordul
  ALL_GOOD sub care a plecat e valid (revocat → dispare), cel mult `ALL_GOOD_VISIBLE_FOR`.

Accesul se recalculează la fiecare citire (regula 9, `family.access.may_receive`).
"""

from __future__ import annotations

from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session, aliased

from app.contracts import DeliveryStatus, InboxItem, ProposalKind, SignalType
from app.db import Delivery, Member, Signal
from app.db_connection import SignalDetail
from app.family.access import may_receive, recipient_rights

PROPOSAL_VISIBLE_FOR = timedelta(days=7)
ALL_GOOD_VISIBLE_FOR = timedelta(days=31)
_HIDDEN = (DeliveryStatus.FAILED.value, DeliveryStatus.ACKNOWLEDGED.value)


def connection_items(db: Session, member: Member, now: datetime) -> tuple[list[InboxItem], list[str]]:
    rows = [*_proposal_rows(db, member, now), *_all_good_rows(db, member, now)]
    rights = recipient_rights(db, member.id, (row[1] for row in rows), now)
    items: list[InboxItem] = []
    delivery_ids: list[str] = []
    for delivery_id, signal, detail, subject in rows:
        if not may_receive(signal, subject, member, rights):
            continue
        delivery_ids.append(delivery_id)
        items.append(_item(signal, detail, subject))
    return items, delivery_ids


def _proposal_rows(db: Session, member: Member, now: datetime) -> list:
    subject = aliased(Member)
    return list(
        db.execute(
            select(Delivery.id, Signal, SignalDetail, subject)
            .join(Signal, Signal.signal_id == Delivery.signal_id)
            .outerjoin(SignalDetail, SignalDetail.signal_id == Signal.signal_id)
            .join(subject, subject.id == Signal.subject_id)
            .where(
                Delivery.recipient_id == member.id,
                Delivery.status.not_in(_HIDDEN),
                Signal.type == SignalType.PROPOSAL.value,
                Signal.created_at >= now - PROPOSAL_VISIBLE_FOR,
            )
            .distinct(Signal.subject_id)
            .order_by(Signal.subject_id, Signal.created_at.desc())
        ).all()
    )


def _all_good_rows(db: Session, member: Member, now: datetime) -> list:
    subject = aliased(Member)
    return list(
        db.execute(
            select(Delivery.id, Signal, SignalDetail, subject)
            .join(Signal, Signal.signal_id == Delivery.signal_id)
            .outerjoin(SignalDetail, SignalDetail.signal_id == Signal.signal_id)
            .join(subject, subject.id == Signal.subject_id)
            .where(
                Delivery.recipient_id == member.id,
                Delivery.status != DeliveryStatus.FAILED.value,
                Signal.type == SignalType.ALL_GOOD.value,
                Signal.created_at >= now - ALL_GOOD_VISIBLE_FOR,
            )
            .distinct(Signal.subject_id)
            .order_by(Signal.subject_id, Signal.created_at.desc())
        ).all()
    )


def _item(signal: Signal, detail: SignalDetail | None, subject: Member) -> InboxItem:
    return InboxItem(
        kind=SignalType(signal.type),
        subject_id=subject.id,
        subject_name=subject.display_name,
        created_at=signal.created_at,
        signal_id=signal.signal_id,
        proposal_kind=ProposalKind(detail.kind) if detail and detail.kind else None,
        period_days=detail.period_days if detail else None,
        messages_checked=detail.messages_checked if detail else None,
        warnings=detail.warnings if detail else None,
        help_requests=detail.help_requests if detail else None,
    )
