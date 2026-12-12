"""Incidentul: deschiderea (o singură tranzacție), preluarea, închiderea și citirea.

Mașina de stări: HELP_REQUESTED → ACCEPTED → CLOSED (sau direct HELP_REQUESTED → CLOSED).
Apelantul face commit.
"""

from __future__ import annotations

import logging
from collections.abc import Sequence
from datetime import datetime, timedelta

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.config import settings
from app.contracts import (
    DeliveryStatus,
    IncidentOut,
    IncidentState,
    Situation,
    SignalType,
    Urgency,
)
from app.db import Incident, Member, Outbox, OutboxKind, OutboxStatus, Signal, new_id
from app.family import errors
from app.family.access import Access, live_delivery, signal_access
from app.family.contacts import touch_contact
from app.family.coordinator import choose_helper
from app.family.deliveries import add_deliveries, insert_signal, live_recipients, signal_delivery_status
from app.family.helpers import order_by_priority
from app.family.records import DeliveredSignal, SignalRecord

log = logging.getLogger(__name__)

_NOT_FOUND = "Cererea nu există sau nu ți-a fost trimisă."
_ACCESS_LOST = "Nu mai ai acces la această cerere: permisiunea a fost oprită sau a expirat."
_ONLY_HELPER = "Doar omul de sprijin care a primit cererea o poate prelua."
_ALREADY_CLOSED = "Cererea a fost deja închisă."


# ------------------------------------------------------------------ deschiderea


def open_incident(
    db: Session,
    record: SignalRecord,
    *,
    recipients: Sequence[str],
    request_id: str,
    now: datetime,
) -> DeliveredSignal:
    """signals + incidents (HELP_REQUESTED) + deliveries PENDING + outbox PUSH (+ ESCALATE).

    La un `signal_id` existent (aceeași cerere retrimisă) întoarce incidentul existent.
    """
    if not record.is_help:
        raise ValueError("open_incident primește doar HELP_REQUEST sau HELP_NOW")
    if not recipients:
        raise ValueError("open_incident are nevoie de cel puțin un destinatar")
    if not insert_signal(db, record):
        return existing_outcome(db, record.signal_id, record.subject_id)

    incident = Incident(
        id=new_id("inc"),
        signal_id=record.signal_id,
        state=IncidentState.HELP_REQUESTED.value,
        assigned_helper_id=choose_helper(recipients),
        opened_at=now,
    )
    db.add(incident)
    add_deliveries(
        db,
        signal_id=record.signal_id,
        signal_type=record.type,
        request_id=request_id,
        recipients=recipients,
        now=now,
        push=True,
    )
    if record.type == SignalType.HELP_REQUEST.value:
        db.add(
            Outbox(
                id=new_id("obx"),
                kind=OutboxKind.ESCALATE.value,
                payload={"incident_id": incident.id},
                status=OutboxStatus.PENDING.value,
                attempts=0,
                run_after=now + timedelta(seconds=settings.escalation_seconds),
                created_at=now,
            )
        )
    db.flush()
    return DeliveredSignal(record.signal_id, created=True, recipients=tuple(recipients), incident_id=incident.id)


def existing_outcome(db: Session, signal_id: str, subject_id: str) -> DeliveredSignal:
    incident_id = db.scalar(select(Incident.id).where(Incident.signal_id == signal_id))
    recipients = order_by_priority(db, subject_id, live_recipients(db, signal_id))
    return DeliveredSignal(signal_id, created=False, recipients=recipients, incident_id=incident_id)


def cancel_escalations(db: Session, incident_id: str) -> None:
    db.execute(
        update(Outbox)
        .where(
            Outbox.kind == OutboxKind.ESCALATE.value,
            Outbox.status == OutboxStatus.PENDING.value,
            Outbox.payload["incident_id"].astext == incident_id,
        )
        .values(status=OutboxStatus.CANCELLED.value)
    )


# ------------------------------------------------------- preluarea și închiderea


def _lock_escalations(db: Session, incident_id: str) -> None:
    """Blochează întâi rândurile ESCALATE ale incidentului, apoi incidentul: aceeași ordine ca
    worker-ul (Outbox, apoi Incident), ca să nu apară un blocaj reciproc între cele două."""
    db.execute(
        select(Outbox.id)
        .where(
            Outbox.kind == OutboxKind.ESCALATE.value,
            Outbox.status == OutboxStatus.PENDING.value,
            Outbox.payload["incident_id"].astext == incident_id,
        )
        .with_for_update()
    )


def _locked(db: Session, incident_id: str) -> tuple[Incident, Signal]:
    _lock_escalations(db, incident_id)
    row = db.execute(
        select(Incident, Signal)
        .join(Signal, Signal.signal_id == Incident.signal_id)
        .where(Incident.id == incident_id)
        .with_for_update(of=Incident)
    ).first()
    if row is None:
        raise errors.not_found(_NOT_FOUND)
    return row[0], row[1]


def _acknowledge(db: Session, signal_id: str, member_id: str, now: datetime) -> None:
    delivery = live_delivery(db, signal_id, member_id)
    if delivery is not None and delivery.status != DeliveryStatus.ACKNOWLEDGED.value:
        delivery.status = DeliveryStatus.ACKNOWLEDGED.value
        delivery.updated_at = now


def accept_incident(db: Session, incident_id: str, member: Member, now: datetime) -> IncidentState:
    incident, signal = _locked(db, incident_id)
    access = signal_access(db, signal, member, now)
    if access is Access.NONE:
        raise errors.not_found(_NOT_FOUND)
    if access is Access.OWNER:
        raise errors.forbidden(_ONLY_HELPER)
    if access is Access.LOST:
        raise errors.forbidden(_ACCESS_LOST)
    if incident.state == IncidentState.CLOSED.value:
        raise errors.conflict(_ALREADY_CLOSED)
    _acknowledge(db, signal.signal_id, member.id, now)
    if incident.state == IncidentState.HELP_REQUESTED.value:
        incident.state = IncidentState.ACCEPTED.value
        incident.accepted_at = now
        incident.assigned_helper_id = member.id
        cancel_escalations(db, incident.id)
        touch_contact(db, member.id, signal.subject_id, now)  # agentul Legătură: au interacționat
        log.info("incident.accepted incident_id=%s helper_id=%s", incident.id, member.id)
    return IncidentState(incident.state)


def close_incident(db: Session, incident_id: str, member: Member, now: datetime) -> IncidentState:
    incident, signal = _locked(db, incident_id)
    access = signal_access(db, signal, member, now)
    if access is Access.NONE:
        raise errors.not_found(_NOT_FOUND)
    if access is Access.LOST:
        raise errors.forbidden(_ACCESS_LOST)
    if incident.state == IncidentState.CLOSED.value:
        return IncidentState.CLOSED
    if access is Access.RECIPIENT:
        _acknowledge(db, signal.signal_id, member.id, now)
    incident.state = IncidentState.CLOSED.value
    incident.closed_at = now
    cancel_escalations(db, incident.id)
    log.info("incident.closed incident_id=%s by=%s", incident.id, access.value)
    return IncidentState.CLOSED


# ------------------------------------------------------------------- citirea


def incident_view(db: Session, incident_id: str, member: Member, now: datetime) -> IncidentOut:
    """Pentru titular și pentru destinatarii cu acces valid; cine l-a pierdut primește 403."""
    row = db.execute(
        select(Incident, Signal).join(Signal, Signal.signal_id == Incident.signal_id).where(Incident.id == incident_id)
    ).first()
    if row is None:
        raise errors.not_found(_NOT_FOUND)
    incident, signal = row[0], row[1]
    access = signal_access(db, signal, member, now)
    if access is Access.NONE:
        raise errors.not_found(_NOT_FOUND)
    if access is Access.LOST:
        raise errors.forbidden(_ACCESS_LOST)
    return _to_out(db, incident, signal)


def _to_out(db: Session, incident: Incident, signal: Signal) -> IncidentOut:
    subject = db.get(Member, signal.subject_id)
    helper = db.get(Member, incident.assigned_helper_id)
    return IncidentOut(
        incident_id=incident.id,
        subject_id=signal.subject_id,
        state=IncidentState(incident.state),
        situation=Situation(signal.situation) if signal.situation else None,
        urgency=Urgency(signal.urgency or Urgency.HIGH.value),
        subject_name=subject.display_name if subject else "",
        helper_name=helper.display_name if helper else None,
        delivery_status=signal_delivery_status(db, signal.signal_id),
    )


def incident_summary(db: Session, incident_id: str) -> tuple[IncidentState, DeliveryStatus | None]:
    """Starea și cea mai avansată livrare, pentru răspunsul la `POST /companion/help`."""
    incident = db.get(Incident, incident_id)
    if incident is None:
        raise errors.not_found(_NOT_FOUND)
    return IncidentState(incident.state), signal_delivery_status(db, incident.signal_id)
