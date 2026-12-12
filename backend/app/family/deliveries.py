"""Semnalele, livrările și rândurile din outbox, scrise în aceeași tranzacție cu cererea.

Regulile de livrare (ARCHITECTURE, „API”): `signals`, `deliveries` și `outbox` se scriu
împreună; worker-ul trimite și reîncearcă, fără dubluri. Payload-ul din outbox conține doar
identificatori.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import DeliveryStatus, SignalType
from app.db import Delivery, Outbox, OutboxKind, OutboxStatus, Signal, new_id
from app.family.records import DeliveredSignal, SignalRecord

# Ordinea stărilor unei livrări; FAILED e cea mai puțin avansată.
DELIVERY_RANK: dict[str, int] = {
    DeliveryStatus.FAILED.value: 0,
    DeliveryStatus.PENDING.value: 1,
    DeliveryStatus.SENT.value: 2,
    DeliveryStatus.DELIVERED.value: 3,
    DeliveryStatus.ACKNOWLEDGED.value: 4,
}
NOT_YET_SEEN: tuple[str, ...] = (DeliveryStatus.PENDING.value, DeliveryStatus.SENT.value)


def insert_signal(db: Session, record: SignalRecord) -> bool:
    """Inserează semnalul; False dacă `signal_id` există deja (cererea retrimisă)."""
    statement = (
        insert(Signal)
        .values(**record.as_row())
        .on_conflict_do_nothing(index_elements=[Signal.signal_id])
        .returning(Signal.signal_id)
    )
    return db.execute(statement).first() is not None


def add_deliveries(
    db: Session,
    *,
    signal_id: str,
    signal_type: str,
    request_id: str,
    recipients: Sequence[str],
    now: datetime,
    push: bool,
) -> tuple[str, ...]:
    """O livrare PENDING pe destinatar (unic pe request_id + recipient_id) și, la cerere, un PUSH."""
    created: list[str] = []
    for recipient_id in recipients:
        statement = (
            insert(Delivery)
            .values(
                id=new_id("dlv"),
                signal_id=signal_id,
                recipient_id=recipient_id,
                status=DeliveryStatus.PENDING.value,
                request_id=request_id,
                updated_at=now,
            )
            .on_conflict_do_nothing(constraint="uq_deliveries_request_recipient")
            .returning(Delivery.id)
        )
        delivery_id = db.execute(statement).scalar()
        if delivery_id is None:
            continue
        created.append(delivery_id)
        if push:
            db.add(
                Outbox(
                    id=new_id("obx"),
                    kind=OutboxKind.PUSH.value,
                    payload={"delivery_id": delivery_id, "kind": signal_type},
                    status=OutboxStatus.PENDING.value,
                    attempts=0,
                    run_after=now,
                    created_at=now,
                )
            )
    return tuple(created)


def live_recipients(db: Session, signal_id: str) -> tuple[str, ...]:
    rows = db.scalars(
        select(Delivery.recipient_id)
        .where(Delivery.signal_id == signal_id, Delivery.status != DeliveryStatus.FAILED.value)
        .order_by(Delivery.recipient_id)
    )
    return tuple(rows)


def all_recipients(db: Session, signal_id: str) -> frozenset[str]:
    return frozenset(db.scalars(select(Delivery.recipient_id).where(Delivery.signal_id == signal_id)))


def most_advanced(statuses: Iterable[str]) -> DeliveryStatus | None:
    known = [status for status in statuses if status in DELIVERY_RANK]
    if not known:
        return None
    return DeliveryStatus(max(known, key=DELIVERY_RANK.__getitem__))


def signal_delivery_status(db: Session, signal_id: str) -> DeliveryStatus | None:
    return most_advanced(db.scalars(select(Delivery.status).where(Delivery.signal_id == signal_id)))


def mark_delivered(db: Session, delivery_ids: Sequence[str], now: datetime) -> None:
    """Inbox-ul citit: PENDING/SENT → DELIVERED (nu coboară o livrare deja confirmată)."""
    if not delivery_ids:
        return
    db.execute(
        update(Delivery)
        .where(Delivery.id.in_(delivery_ids), Delivery.status.in_(NOT_YET_SEEN))
        .values(status=DeliveryStatus.DELIVERED.value, updated_at=now)
    )


def record_status_signal(
    db: Session, record: SignalRecord, recipients: Sequence[str], now: datetime
) -> DeliveredSignal:
    """SHIELD_STATUS: semnalul, livrările către adulți și, doar la oprire, notificarea generică.

    Fără incident și fără consimțământ (regula 5). Repornirea scutului (`active=true`) nu
    trimite notificare (principiul 9: fără notificări care aduc omul înapoi); se vede în inbox.
    """
    if not insert_signal(db, record):
        return DeliveredSignal(record.signal_id, created=False, recipients=live_recipients(db, record.signal_id))
    add_deliveries(
        db,
        signal_id=record.signal_id,
        signal_type=SignalType.SHIELD_STATUS.value,
        request_id=record.signal_id,
        recipients=recipients,
        now=now,
        push=record.active is False,
    )
    return DeliveredSignal(record.signal_id, created=True, recipients=tuple(recipients))
