"""`GET /inbox`: cererile pentru omul de sprijin și starea scutului pentru adulți.

Fără conținut: doar tipul, cine, situația din catalog, urgența, starea. Accesul se
recalculează la fiecare citire (regula 9, `family.access`): HELP_NOW doar cât destinatarul e
om de sprijin activ, HELP_REQUEST doar cu acordul sub care a plecat cererea. Citirea marchează
livrările ca DELIVERED. PROPOSAL și ALL_GOOD: `family/inbox_connection.py`.
"""

from __future__ import annotations

from datetime import datetime, timedelta

from sqlalchemy import or_, select
from sqlalchemy.orm import Session, aliased

from app.contracts import (
    DeliveryStatus,
    InboxItem,
    IncidentState,
    Role,
    Situation,
    SignalType,
    Urgency,
)
from app.db import Delivery, Incident, Member, Signal
from app.family.access import RecipientRights, may_receive, recipient_rights
from app.family.deliveries import mark_delivered
from app.family.inbox_connection import connection_items

INBOX_LIMIT = 50
# O cerere închisă mai rămâne o zi în inbox, ca omul de sprijin să vadă că s-a rezolvat.
CLOSED_VISIBLE_FOR = timedelta(hours=24)
_HELP_TYPES = (SignalType.HELP_REQUEST.value, SignalType.HELP_NOW.value)


def build_inbox(db: Session, member: Member, now: datetime) -> list[InboxItem]:
    help_items, help_ids = _help_items(db, member, now)
    shield_items, shield_ids = _shield_items(db, member) if member.role == Role.ADULT.value else ([], [])
    family_items, family_ids = connection_items(db, member, now)  # PROPOSAL, ALL_GOOD
    mark_delivered(db, [*help_ids, *shield_ids, *family_ids], now)
    return sorted([*help_items, *shield_items, *family_items], key=lambda item: item.created_at, reverse=True)


def _help_items(db: Session, member: Member, now: datetime) -> tuple[list[InboxItem], list[str]]:
    subject = aliased(Member)
    rows = db.execute(
        select(Delivery.id, Signal, Incident.id, Incident.state, subject)
        .join(Signal, Signal.signal_id == Delivery.signal_id)
        .join(Incident, Incident.signal_id == Signal.signal_id)
        .join(subject, subject.id == Signal.subject_id)
        .where(
            Delivery.recipient_id == member.id,
            Delivery.status != DeliveryStatus.FAILED.value,
            Signal.type.in_(_HELP_TYPES),
            or_(
                Incident.state != IncidentState.CLOSED.value,
                Incident.closed_at >= now - CLOSED_VISIBLE_FOR,
            ),
        )
        .order_by(Signal.created_at.desc())
        .limit(INBOX_LIMIT)
    ).all()
    rights = recipient_rights(db, member.id, (row[1] for row in rows), now)
    items: list[InboxItem] = []
    delivery_ids: list[str] = []
    for delivery_id, signal, incident_id, state, subject_row in rows:
        if not may_receive(signal, subject_row, member, rights):
            continue
        delivery_ids.append(delivery_id)
        items.append(
            InboxItem(
                kind=SignalType(signal.type),
                incident_id=incident_id,
                subject_id=subject_row.id,
                subject_name=subject_row.display_name,
                situation=Situation(signal.situation) if signal.situation else None,
                urgency=Urgency(signal.urgency) if signal.urgency else None,
                state=IncidentState(state),
                created_at=signal.created_at,
            )
        )
    return items, delivery_ids


def _shield_items(db: Session, member: Member) -> tuple[list[InboxItem], list[str]]:
    """Cel mai recent SHIELD_STATUS primit, pentru fiecare minor din familie."""
    subject = aliased(Member)
    rows = db.execute(
        select(Delivery.id, Signal, subject)
        .join(Signal, Signal.signal_id == Delivery.signal_id)
        .join(subject, subject.id == Signal.subject_id)
        .where(
            Delivery.recipient_id == member.id,
            Delivery.status != DeliveryStatus.FAILED.value,
            Signal.type == SignalType.SHIELD_STATUS.value,
        )
        .distinct(Signal.subject_id)
        .order_by(Signal.subject_id, Signal.created_at.desc())
    ).all()
    items: list[InboxItem] = []
    delivery_ids: list[str] = []
    for delivery_id, signal, subject_row in rows:
        if not may_receive(signal, subject_row, member, RecipientRights()):
            continue
        delivery_ids.append(delivery_id)
        items.append(
            InboxItem(
                kind=SignalType.SHIELD_STATUS,
                subject_id=subject_row.id,
                subject_name=subject_row.display_name,
                active=signal.active,
                created_at=signal.created_at,
            )
        )
    return items, delivery_ids
