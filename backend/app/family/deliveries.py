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
from app.family.availability import DEFERRABLE_PUSH_SIGNALS
from app.family.availability_store import quiet_push_times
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
_NOT_FAILED: tuple[str, ...] = tuple(s.value for s in DeliveryStatus if s != DeliveryStatus.FAILED)
# Marcajul din payload-ul unui PUSH amânat pentru orele de liniște (doar acestea se pot înlocui).
DEFERRED_MARK = "quiet_hours"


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
    """O livrare PENDING pe destinatar (unic pe request_id + recipient_id) și, la cerere, un PUSH.

    Pentru un semnal care nu e urgent (`DEFERRABLE_PUSH_SIGNALS`: SHIELD_STATUS și PROPOSAL), PUSH-ul
    către cineva aflat în orele lui de liniște primește `run_after` = sfârșitul lor și, în payload,
    marcajul `deferred=quiet_hours`; livrarea apare oricum imediat în inbox. Notificările HELP_*
    pleacă mereu imediat.
    """
    created: list[str] = []
    push_after = (
        quiet_push_times(db, recipients, now) if push and signal_type in DEFERRABLE_PUSH_SIGNALS else {}
    )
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
                    payload=_push_payload(delivery_id, signal_type, deferred=recipient_id in push_after),
                    status=OutboxStatus.PENDING.value,
                    attempts=0,
                    run_after=push_after.get(recipient_id, now),
                    created_at=now,
                )
            )
    return tuple(created)


def cancel_unseen(
    db: Session,
    *,
    subject_id: str,
    signal_type: str,
    recipient_ids: Sequence[str],
    now: datetime,
    include_seen: bool = False,
) -> tuple[str, ...]:
    """Livrările încă nevăzute (PENDING/SENT) ale semnalelor de acest tip ale titularului, către
    acești destinatari, trec pe FAILED; rândurile lor PUSH PENDING trec pe CANCELLED.

    `include_seen=True` trece pe FAILED și livrările deja văzute (DELIVERED/ACKNOWLEDGED): citirea
    cere o livrare ne-eșuată, deci un om de sprijin scos din listă și adăugat din nou nu mai poate
    redeschide cererile vechi.

    Ordinea blocărilor ca la worker: întâi rândurile Outbox, apoi livrările (fără blocaj reciproc).
    Întoarce id-urile livrărilor trecute pe FAILED.
    """
    if not recipient_ids:
        return ()
    signal_ids = select(Signal.signal_id).where(Signal.subject_id == subject_id, Signal.type == signal_type)
    statuses = _NOT_FAILED if include_seen else NOT_YET_SEEN
    candidates = list(
        db.scalars(
            select(Delivery.id).where(
                Delivery.recipient_id.in_(tuple(recipient_ids)),
                Delivery.status.in_(statuses),
                Delivery.signal_id.in_(signal_ids),
            )
        )
    )
    if not candidates:
        return ()
    db.execute(
        select(Outbox.id)
        .where(
            Outbox.kind == OutboxKind.PUSH.value,
            Outbox.status == OutboxStatus.PENDING.value,
            Outbox.payload["delivery_id"].astext.in_(candidates),
        )
        .with_for_update()
    )
    failed = tuple(
        db.scalars(
            update(Delivery)
            .where(Delivery.id.in_(candidates), Delivery.status.in_(statuses))
            .values(status=DeliveryStatus.FAILED.value, updated_at=now)
            .returning(Delivery.id)
        )
    )
    if failed:
        db.execute(
            update(Outbox)
            .where(
                Outbox.kind == OutboxKind.PUSH.value,
                Outbox.status == OutboxStatus.PENDING.value,
                Outbox.payload["delivery_id"].astext.in_(failed),
            )
            .values(status=OutboxStatus.CANCELLED.value)
        )
    return failed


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
    Nici nu anulează notificarea amânată a unei opriri (principiul 6): familia află oricum.
    """
    if not insert_signal(db, record):
        return DeliveredSignal(record.signal_id, created=False, recipients=live_recipients(db, record.signal_id))
    if record.active is False:
        replace_deferred_off_pushes(
            db, subject_id=record.subject_id, recipient_ids=recipients, keep_signal_id=record.signal_id
        )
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


def _push_payload(delivery_id: str, signal_type: str, *, deferred: bool) -> dict[str, str]:
    payload = {"delivery_id": delivery_id, "kind": signal_type}
    return {**payload, "deferred": DEFERRED_MARK} if deferred else payload


def replace_deferred_off_pushes(
    db: Session, *, subject_id: str, recipient_ids: Sequence[str], keep_signal_id: str
) -> int:
    """Un „scut oprit” nou înlocuiește notificarea „oprit” încă amânată pentru orele de liniște,
    către aceiași destinatari: rândul vechi trece pe CANCELLED, iar cel nou (amânat sau imediat)
    rămâne singurul, deci omul primește o singură notificare „O protecție s-a oprit”.

    Principiul 6: o repornire (`active=true`) NU anulează nimic; notificarea despre oprire pleacă
    oricum la sfârșitul orelor de liniște. Se ating doar rândurile marcate `deferred=quiet_hours`,
    niciodată cele aflate în reîncercare după o eroare FCM.
    """
    if not recipient_ids:
        return 0
    old_off = (
        select(Delivery.id)
        .join(Signal, Signal.signal_id == Delivery.signal_id)
        .where(
            Signal.subject_id == subject_id,
            Signal.type == SignalType.SHIELD_STATUS.value,
            Signal.active.is_(False),
            Signal.signal_id != keep_signal_id,
            Delivery.recipient_id.in_(tuple(recipient_ids)),
        )
    )
    cancelled = db.scalars(
        update(Outbox)
        .where(
            Outbox.kind == OutboxKind.PUSH.value,
            Outbox.status == OutboxStatus.PENDING.value,
            Outbox.payload["deferred"].astext == DEFERRED_MARK,
            Outbox.payload["delivery_id"].astext.in_(old_off),
        )
        .values(status=OutboxStatus.CANCELLED.value)
        .returning(Outbox.id)
    ).all()
    return len(cancelled)
