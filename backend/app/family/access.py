"""Regula 9 a porții: accesul se verifică din nou la fiecare citire.

Un destinatar al cărui consimțământ a fost revocat sau a expirat între timp nu mai vede
cererea (`/inbox`) și nu o mai poate deschide (`/incidents/{id}` → 403). `HELP_NOW` nu
depinde de consimțământ (regula 4); `SHIELD_STATUS` ajunge doar la adulții familiei (regula 5).
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import datetime
from enum import StrEnum

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts import DeliveryStatus, Role, SignalType
from app.db import ConsentGrant, Delivery, Member, Signal


class Access(StrEnum):
    OWNER = "OWNER"          # titularul semnalului
    RECIPIENT = "RECIPIENT"  # destinatar, cu acces valid acum
    LOST = "LOST"            # a fost destinatar, dar a pierdut accesul (revocare, expirare)
    NONE = "NONE"            # n-a avut niciodată legătură cu semnalul


def grant_is_valid(grant: ConsentGrant, now: datetime) -> bool:
    if grant.revoked_at is not None:
        return False
    return grant.expires_at is None or grant.expires_at > now


def valid_grant(
    db: Session, owner_id: str, recipient_id: str, signal_type: SignalType, now: datetime
) -> ConsentGrant | None:
    grants = db.scalars(
        select(ConsentGrant)
        .where(
            ConsentGrant.owner_id == owner_id,
            ConsentGrant.recipient_id == recipient_id,
            ConsentGrant.signal_type == signal_type.value,
        )
        .order_by(ConsentGrant.created_at)
    )
    return next((grant for grant in grants if grant_is_valid(grant, now)), None)


def owners_granting(db: Session, recipient_id: str, signal_type: SignalType, now: datetime) -> frozenset[str]:
    """Titularii care îi permit acum destinatarului tipul de semnal (pentru inbox, într-o interogare)."""
    grants = db.scalars(
        select(ConsentGrant).where(
            ConsentGrant.recipient_id == recipient_id,
            ConsentGrant.signal_type == signal_type.value,
        )
    )
    return frozenset(grant.owner_id for grant in grants if grant_is_valid(grant, now))


def may_receive(
    signal_type: str,
    subject: Member | None,
    recipient: Member,
    granting_owners: Iterable[str],
) -> bool:
    """Regulile de citire pentru un destinatar care are deja o livrare ne-eșuată."""
    if signal_type == SignalType.HELP_NOW.value:
        return True
    if signal_type == SignalType.HELP_REQUEST.value:
        return subject is not None and subject.id in set(granting_owners)
    if signal_type == SignalType.SHIELD_STATUS.value:
        return (
            subject is not None
            and recipient.role == Role.ADULT.value
            and recipient.family_id == subject.family_id
        )
    return False


def live_delivery(db: Session, signal_id: str, member_id: str) -> Delivery | None:
    return db.scalar(
        select(Delivery).where(
            Delivery.signal_id == signal_id,
            Delivery.recipient_id == member_id,
            Delivery.status != DeliveryStatus.FAILED.value,
        )
    )


def signal_access(db: Session, signal: Signal, member: Member, now: datetime) -> Access:
    """Cine este `member` față de semnal, recalculat la fiecare citire."""
    if signal.subject_id == member.id:
        return Access.OWNER
    had_delivery = db.scalar(
        select(Delivery.id).where(Delivery.signal_id == signal.signal_id, Delivery.recipient_id == member.id)
    )
    if had_delivery is None:
        return Access.NONE
    if live_delivery(db, signal.signal_id, member.id) is None:
        return Access.LOST
    subject = db.get(Member, signal.subject_id)
    owners: frozenset[str] = frozenset()
    if signal.type == SignalType.HELP_REQUEST.value:
        owners = owners_granting(db, member.id, SignalType.HELP_REQUEST, now)
    return Access.RECIPIENT if may_receive(signal.type, subject, member, owners) else Access.LOST
