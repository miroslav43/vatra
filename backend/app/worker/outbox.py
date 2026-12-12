"""Un rând din outbox pe tranzacție, luat cu `FOR UPDATE SKIP LOCKED`.

- PUSH: notificarea generică pentru o livrare PENDING; reușită (sau FCM neconfigurat / fără
  token) → livrarea SENT, rândul DONE; eroare trecătoare → 3 reîncercări (2, 4, 8 s), apoi
  FAILED, iar livrarea rămâne PENDING (o citește polling-ul).
- ESCALATE: `gate.escalate()` dacă incidentul e încă HELP_REQUESTED; un singur nivel, rândul DONE.
- PROPOSAL: înainte de push se reverifică dreptul destinatarului (legătura activă); fără drept,
  livrarea → FAILED și rândul → CANCELLED.
"""

from __future__ import annotations

import logging
import time
from datetime import datetime, timedelta
from typing import Any

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app import gate
from app.contracts import DeliveryStatus, IncidentState, SignalType
from app.db import Delivery, Device, Incident, Outbox, OutboxKind, OutboxStatus, session_scope, utcnow
from app.family.connection_signals import push_still_allowed
from app.worker import fcm

log = logging.getLogger("vatra.worker")

BACKOFF_SECONDS: tuple[int, ...] = (2, 4, 8)   # 3 reîncercări după prima încercare
MAX_ATTEMPTS = 1 + len(BACKOFF_SECONDS)
_DELIVERED_BY_FALLBACK = (fcm.PushOutcome.SENT, fcm.PushOutcome.NO_CREDENTIALS, fcm.PushOutcome.NO_TOKENS)
_SIGNAL_KINDS = frozenset(item.value for item in SignalType)


def process_next() -> bool:
    """Procesează cel mult un rând scadent. False dacă nu era nimic de făcut."""
    with session_scope() as db:
        now = utcnow()
        row = db.scalar(
            select(Outbox)
            .where(Outbox.status == OutboxStatus.PENDING.value, Outbox.run_after <= now)
            .order_by(Outbox.run_after, Outbox.created_at)
            .limit(1)
            .with_for_update(skip_locked=True)
        )
        if row is None:
            return False
        started = time.monotonic()
        try:
            with db.begin_nested():
                _handle(db, row, now)
        except Exception as exc:  # noqa: BLE001 - un rând stricat nu oprește bucla
            log.error("worker.row_failed outbox_id=%s kind=%s type=%s", row.id, row.kind, type(exc).__name__)
            _retry_or_fail(row, now)
        log.info(
            "worker.row outbox_id=%s kind=%s status=%s attempts=%d ms=%d",
            row.id,
            row.kind,
            row.status,
            row.attempts,
            (time.monotonic() - started) * 1000,
        )
    return True


def _handle(db: Session, row: Outbox, now: datetime) -> None:
    payload: dict[str, Any] = row.payload or {}
    if row.kind == OutboxKind.PUSH.value:
        _handle_push(db, row, payload, now)
    elif row.kind == OutboxKind.ESCALATE.value:
        incident_id = payload.get("incident_id")
        if isinstance(incident_id, str):
            gate.escalate(db, incident_id, now)
        row.attempts += 1
        row.status = OutboxStatus.DONE.value
    else:
        row.status = OutboxStatus.FAILED.value


def _handle_push(db: Session, row: Outbox, payload: dict[str, Any], now: datetime) -> None:
    delivery_id = payload.get("delivery_id")
    delivery = db.get(Delivery, delivery_id, with_for_update=True) if isinstance(delivery_id, str) else None
    if delivery is None or delivery.status != DeliveryStatus.PENDING.value or _incident_closed(db, delivery):
        # revocată (FAILED), deja citită prin polling sau cererea s-a închis: nu mai trimitem
        row.status = OutboxStatus.DONE.value
        log.info("worker.push_skipped outbox_id=%s", row.id)
        return

    if not push_still_allowed(db, delivery, now):
        # PROPOSAL: legătura s-a rupt între timp; Outbox e blocat deja, apoi livrarea (ordinea worker-ului)
        delivery.status = DeliveryStatus.FAILED.value
        delivery.updated_at = now
        row.status = OutboxStatus.CANCELLED.value
        log.info("worker.push_cancelled outbox_id=%s delivery_id=%s", row.id, delivery.id)
        return

    kind = payload.get("kind")
    kind = kind if isinstance(kind, str) and kind in _SIGNAL_KINDS else SignalType.HELP_REQUEST.value
    tokens = tuple(
        db.scalars(
            select(Device.push_token).where(
                Device.member_id == delivery.recipient_id,
                Device.revoked_at.is_(None),
                Device.push_token.is_not(None),
            )
        )
    )
    result = fcm.send_generic(tokens, kind)
    if result.invalid_tokens:
        db.execute(update(Device).where(Device.push_token.in_(result.invalid_tokens)).values(push_token=None))

    row.attempts += 1
    if result.outcome in _DELIVERED_BY_FALLBACK:
        delivery.status = DeliveryStatus.SENT.value
        delivery.updated_at = now
        row.status = OutboxStatus.DONE.value
        log.info(
            "worker.push delivery_id=%s recipient_id=%s outcome=%s devices=%d",
            delivery.id,
            delivery.recipient_id,
            result.outcome.value,
            len(tokens),
        )
        return
    _schedule_retry(row, now)


def _incident_closed(db: Session, delivery: Delivery) -> bool:
    state = db.scalar(select(Incident.state).where(Incident.signal_id == delivery.signal_id))
    return state == IncidentState.CLOSED.value


def _schedule_retry(row: Outbox, now: datetime) -> None:
    if row.attempts >= MAX_ATTEMPTS:
        row.status = OutboxStatus.FAILED.value
        log.warning("worker.push_gave_up outbox_id=%s attempts=%d", row.id, row.attempts)
        return
    delay = BACKOFF_SECONDS[min(row.attempts, len(BACKOFF_SECONDS)) - 1]
    row.run_after = now + timedelta(seconds=delay)


def _retry_or_fail(row: Outbox, now: datetime) -> None:
    """După o excepție (savepoint-ul a fost anulat): încă o încercare consumată."""
    row.attempts += 1
    if row.kind != OutboxKind.PUSH.value:
        row.status = OutboxStatus.FAILED.value
        return
    _schedule_retry(row, now)
