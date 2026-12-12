"""Consimțămintele titularului: citire, creare, `auto_send`, revocare (principiul 10).

Crearea (`POST /me/consents`): doar titularul își face acordul, doar către un om de sprijin
activ al lui și doar dacă nu există deja unul activ pentru aceeași pereche și tip.

Revocarea: `revoked_at`, `version + 1`, iar livrările încă nevăzute ale acelui consimțământ
(PENDING sau SENT, către acel destinatar, pentru semnalele de acel tip ale titularului)
trec pe FAILED; rândurile PUSH PENDING ale lor trec pe CANCELLED. Citirile ulterioare
sunt respinse de `family.access` (regula 9). Aceeași revocare o folosește și scoaterea
unui om de sprijin din listă (`family.support.set_helpers`).

Ordinea blocărilor, peste tot: SupportLink → ConsentGrant → Outbox → Delivery.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.orm import Session, aliased

from app.contracts import ConsentCreate, ConsentOut, ConsentUpdate, DeliveryStatus, SignalType
from app.db import (
    ConsentGrant,
    Delivery,
    Member,
    Outbox,
    OutboxKind,
    OutboxStatus,
    Signal,
    SupportLink,
    new_id,
)
from app.family import errors
from app.family.access import grant_is_valid
from app.family.deliveries import NOT_YET_SEEN

log = logging.getLogger(__name__)

_NOT_FOUND = "Consimțământul nu există."
_NO_CHANGE = "Nu ai trimis nicio schimbare: alege auto_send sau revoked."
_REVOKED_FOREVER = "Acest consimțământ a fost oprit și nu se mai poate reporni din aplicație."
_NOT_A_HELPER = (
    "Poți trimite cereri de ajutor doar oamenilor tăi de sprijin. "
    "Alege-l întâi în „Oamenii mei de sprijin”."
)
_ALREADY_ACTIVE = "Ai deja un acord pentru acest om de sprijin. Îl poți schimba din „Ce se trimite despre mine”."


def list_consents(db: Session, owner_id: str) -> list[ConsentOut]:
    recipient = aliased(Member)
    rows = db.execute(
        select(ConsentGrant, recipient.display_name)
        .join(recipient, recipient.id == ConsentGrant.recipient_id)
        .where(ConsentGrant.owner_id == owner_id)
        .order_by(ConsentGrant.created_at, ConsentGrant.id)
    )
    return [_to_out(grant, name) for grant, name in rows]


def create_consent(db: Session, owner: Member, body: ConsentCreate, now: datetime) -> ConsentOut:
    """Acord nou (versiunea 1), titular = `owner`, doar către un om de sprijin activ al lui."""
    link = db.scalar(
        select(SupportLink)
        .where(
            SupportLink.supported_id == owner.id,
            SupportLink.helper_id == body.recipient_id,
            SupportLink.active.is_(True),
        )
        .with_for_update()
    )
    recipient = db.get(Member, body.recipient_id) if link is not None else None
    if recipient is None or recipient.family_id != owner.family_id:
        raise errors.conflict(_NOT_A_HELPER)
    signal_type = SignalType(body.signal_type).value
    existing = db.scalars(
        select(ConsentGrant)
        .where(
            ConsentGrant.owner_id == owner.id,
            ConsentGrant.recipient_id == recipient.id,
            ConsentGrant.signal_type == signal_type,
        )
        .with_for_update()
    )
    if any(grant_is_valid(grant, now) for grant in existing):
        raise errors.conflict(_ALREADY_ACTIVE)
    grant = ConsentGrant(
        id=new_id("grt"),
        owner_id=owner.id,
        recipient_id=recipient.id,
        signal_type=signal_type,
        auto_send=body.auto_send,
        version=1,
        expires_at=None,
        revoked_at=None,
        created_at=now,
    )
    db.add(grant)
    db.flush()
    log.info(
        "consent.created grant_id=%s owner_id=%s recipient_id=%s auto_send=%s",
        grant.id,
        owner.id,
        recipient.id,
        grant.auto_send,
    )
    return _to_out(grant, recipient.display_name)


def revoke_grants_to(db: Session, owner_id: str, recipient_ids: Iterable[str], now: datetime) -> int:
    """Revocă acordurile active ale titularului către acești destinatari. Întoarce câte a revocat."""
    ids = tuple(dict.fromkeys(recipient_ids))
    if not ids:
        return 0
    grants = list(
        db.scalars(
            select(ConsentGrant)
            .where(
                ConsentGrant.owner_id == owner_id,
                ConsentGrant.recipient_id.in_(ids),
                ConsentGrant.revoked_at.is_(None),
            )
            .order_by(ConsentGrant.id)
            .with_for_update()
        )
    )
    for grant in grants:
        _revoke(db, grant, now)
    return len(grants)


def update_consent(db: Session, owner: Member, body: ConsentUpdate, now: datetime) -> ConsentOut:
    """Schimbă `auto_send` și/sau revocă. Orice schimbare crește versiunea consimțământului."""
    if body.auto_send is None and body.revoked is None:
        raise errors.invalid(_NO_CHANGE)
    grant = db.scalar(
        select(ConsentGrant)
        .where(ConsentGrant.id == body.grant_id, ConsentGrant.owner_id == owner.id)
        .with_for_update()
    )
    if grant is None:
        raise errors.not_found(_NOT_FOUND)

    already_revoked = grant.revoked_at is not None
    if already_revoked and (body.revoked is False or body.auto_send is not None):
        raise errors.conflict(_REVOKED_FOREVER)

    auto_send_changed = (
        not already_revoked and body.auto_send is not None and body.auto_send != grant.auto_send
    )
    if auto_send_changed:
        grant.auto_send = body.auto_send
    if not already_revoked and body.revoked:
        _revoke(db, grant, now)
    elif auto_send_changed:
        grant.version += 1
        _log_update(grant)
    name = db.scalar(select(Member.display_name).where(Member.id == grant.recipient_id)) or ""
    return _to_out(grant, name)


def _revoke(db: Session, grant: ConsentGrant, now: datetime) -> None:
    """Revocarea unui acord blocat deja (FOR UPDATE): o singură creștere de versiune."""
    grant.revoked_at = now
    _cancel_pending(db, grant, now)
    grant.version += 1
    _log_update(grant)


def _log_update(grant: ConsentGrant) -> None:
    log.info(
        "consent.updated grant_id=%s version=%d revoked=%s auto_send=%s",
        grant.id,
        grant.version,
        grant.revoked_at is not None,
        grant.auto_send,
    )


def _cancel_pending(db: Session, grant: ConsentGrant, now: datetime) -> None:
    signal_ids = select(Signal.signal_id).where(
        Signal.subject_id == grant.owner_id, Signal.type == grant.signal_type
    )
    candidates = list(
        db.scalars(
            select(Delivery.id).where(
                Delivery.recipient_id == grant.recipient_id,
                Delivery.status.in_(NOT_YET_SEEN),
                Delivery.signal_id.in_(signal_ids),
            )
        )
    )
    if not candidates:
        log.info("consent.revoked grant_id=%s deliveries_failed=0", grant.id)
        return
    # Ordinea blocărilor ca la worker: întâi rândurile Outbox, apoi livrările (fără blocaj reciproc).
    db.execute(
        select(Outbox.id)
        .where(
            Outbox.kind == OutboxKind.PUSH.value,
            Outbox.status == OutboxStatus.PENDING.value,
            Outbox.payload["delivery_id"].astext.in_(candidates),
        )
        .with_for_update()
    )
    failed = list(
        db.scalars(
            update(Delivery)
            .where(Delivery.id.in_(candidates), Delivery.status.in_(NOT_YET_SEEN))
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
    log.info("consent.revoked grant_id=%s deliveries_failed=%d", grant.id, len(failed))


def _to_out(grant: ConsentGrant, recipient_name: str) -> ConsentOut:
    return ConsentOut(
        id=grant.id,
        recipient_id=grant.recipient_id,
        recipient_name=recipient_name,
        signal_type=SignalType(grant.signal_type),
        auto_send=grant.auto_send,
        version=grant.version,
        expires_at=grant.expires_at,
        revoked_at=grant.revoked_at,
    )
