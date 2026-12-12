"""Un rând din outbox pe tranzacție, luat cu `FOR UPDATE SKIP LOCKED`.

- PUSH: notificarea generică pentru o livrare PENDING; reușită (sau FCM neconfigurat / fără
  token) → livrarea SENT, rândul DONE; eroare trecătoare → 3 reîncercări (2, 4, 8 s), apoi
  FAILED, iar livrarea rămâne PENDING (o citește polling-ul).
- ESCALATE: `gate.escalate()` dacă incidentul e încă HELP_REQUESTED; un singur nivel, rândul DONE.
- PROPOSAL: înainte de push se reverifică dreptul destinatarului (legătura activă); fără drept,
  livrarea → FAILED și rândul → CANCELLED.
- KID_PUSH: notificarea generică pentru tutorele unui copil, fără livrare; dacă între timp nu mai e
  tutore, rândul → CANCELLED. Aceleași reîncercări ca la PUSH.
- FAMILY_PUSH: la fel, pentru un om al familiei; dacă între timp nu mai e în familie, CANCELLED.
"""

from __future__ import annotations

import logging
import time
from datetime import datetime, timedelta
from typing import Any

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app import gate
from app.contracts import DeliveryStatus, IncidentState, Role, SignalType
from app.db import (
    Delivery,
    Device,
    Incident,
    Member,
    Outbox,
    OutboxKind,
    OutboxStatus,
    session_scope,
    utcnow,
)
from app.db_kids import KidGuardian
from app.family.connection_signals import push_still_allowed
from app.family.push import FamilyPush
from app.kids.push import KidPush
from app.worker import fcm

log = logging.getLogger("vatra.worker")

BACKOFF_SECONDS: tuple[int, ...] = (2, 4, 8)   # 3 reîncercări după prima încercare
MAX_ATTEMPTS = 1 + len(BACKOFF_SECONDS)
_DELIVERED_BY_FALLBACK = (fcm.PushOutcome.SENT, fcm.PushOutcome.NO_CREDENTIALS, fcm.PushOutcome.NO_TOKENS)
_SIGNAL_KINDS = frozenset(item.value for item in SignalType)
_KID_KINDS = frozenset(item.value for item in KidPush)
_FAMILY_KINDS = frozenset(item.value for item in FamilyPush)
_RETRIED_KINDS = frozenset({OutboxKind.PUSH.value, OutboxKind.KID_PUSH.value, OutboxKind.FAMILY_PUSH.value})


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
    elif row.kind == OutboxKind.KID_PUSH.value:
        _handle_kid_push(db, row, payload, now)
    elif row.kind == OutboxKind.FAMILY_PUSH.value:
        _handle_family_push(db, row, payload, now)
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
    outcome, devices = _send(db, delivery.recipient_id, kind)
    row.attempts += 1
    if outcome in _DELIVERED_BY_FALLBACK:
        delivery.status = DeliveryStatus.SENT.value
        delivery.updated_at = now
        row.status = OutboxStatus.DONE.value
        log.info(
            "worker.push delivery_id=%s recipient_id=%s outcome=%s devices=%d",
            delivery.id,
            delivery.recipient_id,
            outcome.value,
            devices,
        )
        return
    _schedule_retry(row, now)


def _handle_kid_push(db: Session, row: Outbox, payload: dict[str, Any], now: datetime) -> None:
    """Zona copilului: dreptul de tutore se reverifică la trimitere. Felul notificării nu intră în log."""
    kid_id, guardian_id, kind = (payload.get(key) for key in ("kid_id", "guardian_id", "kind"))
    if kind not in _KID_KINDS or not _still_guardian(db, kid_id, guardian_id):
        row.status = OutboxStatus.CANCELLED.value
        log.info("worker.kid_push_cancelled outbox_id=%s", row.id)
        return
    _send_generic(db, row, guardian_id, kind, now)


def _handle_family_push(db: Session, row: Outbox, payload: dict[str, Any], now: datetime) -> None:
    member_id, kind = payload.get("member_id"), payload.get("kind")
    if kind not in _FAMILY_KINDS or not isinstance(member_id, str) or db.get(Member, member_id) is None:
        row.status = OutboxStatus.CANCELLED.value
        log.info("worker.family_push_cancelled outbox_id=%s", row.id)
        return
    _send_generic(db, row, member_id, kind, now)


def _send_generic(db: Session, row: Outbox, member_id: str, kind: str, now: datetime) -> None:
    """O notificare fără livrare: trimisă sau reîncercată. Felul ei nu intră în log."""
    outcome, devices = _send(db, member_id, kind)
    row.attempts += 1
    if outcome in _DELIVERED_BY_FALLBACK:
        row.status = OutboxStatus.DONE.value
        log.info(
            "worker.generic_push outbox_id=%s member_id=%s outcome=%s devices=%d",
            row.id,
            member_id,
            outcome.value,
            devices,
        )
        return
    _schedule_retry(row, now)


def _still_guardian(db: Session, kid_id: object, guardian_id: object) -> bool:
    if not isinstance(kid_id, str) or not isinstance(guardian_id, str):
        return False
    guardian = db.get(Member, guardian_id)
    return (
        guardian is not None
        and guardian.role == Role.ADULT.value
        and db.get(KidGuardian, (kid_id, guardian_id)) is not None
    )


def _send(db: Session, member_id: str, kind: str) -> tuple[fcm.PushOutcome, int]:
    """Notificarea pe toate dispozitivele omului; tokenurile respinse de FCM se șterg."""
    tokens = tuple(
        db.scalars(
            select(Device.push_token).where(
                Device.member_id == member_id,
                Device.revoked_at.is_(None),
                Device.push_token.is_not(None),
            )
        )
    )
    result = fcm.send_generic(tokens, kind)
    if result.invalid_tokens:
        db.execute(update(Device).where(Device.push_token.in_(result.invalid_tokens)).values(push_token=None))
    return result.outcome, len(tokens)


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
    if row.kind not in _RETRIED_KINDS:
        row.status = OutboxStatus.FAILED.value
        return
    _schedule_retry(row, now)
