"""Regula 9 a porții: accesul se verifică din nou la fiecare citire.

Un destinatar care a pierdut dreptul între timp nu mai vede cererea (`/inbox`) și nu o mai poate
deschide (`/incidents/{id}` → 403):

- `HELP_NOW` (fără consimțământ, regula 4): doar cât destinatarul e încă om de sprijin ACTIV al
  titularului (legătura `support_links` activă). Scos din listă, nu mai citește nici cererile deja
  primite, nici pe cele trimise în paralel cu scoaterea.
- `HELP_REQUEST`: doar cu acordul sub care a plecat cererea, încă valid. Pentru destinatarul inițial
  acesta este chiar `Signal.grant_id`; pentru cel la care a ajuns prin escaladare, un acord valid
  creat înainte de momentul în care poarta i-a trimis cererea (intrarea ALLOW din jurnal). Un acord
  nou, făcut după o revocare, nu redeschide cererile trimise sub cel vechi.
- `SHIELD_STATUS` ajunge doar la adulții familiei (regula 5).
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field
from datetime import datetime
from enum import StrEnum

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts import DeliveryStatus, GateDecision, Role, SignalType
from app.db import ConsentGrant, Delivery, JournalEntry, Member, Signal, SupportLink


class Access(StrEnum):
    OWNER = "OWNER"          # titularul semnalului
    RECIPIENT = "RECIPIENT"  # destinatar, cu acces valid acum
    LOST = "LOST"            # a fost destinatar, dar a pierdut accesul (revocare, expirare, scos din listă)
    NONE = "NONE"            # n-a avut niciodată legătură cu semnalul


@dataclass(frozen=True)
class GrantRef:
    id: str
    owner_id: str
    created_at: datetime


@dataclass(frozen=True)
class RecipientRights:
    """Ce poate citi acum un destinatar, încărcat o dată pentru un set de semnale."""

    linked_subjects: frozenset[str] = frozenset()       # cei care îl au om de sprijin activ
    grants: tuple[GrantRef, ...] = ()                   # acordurile HELP_REQUEST valide acum către el
    decided_at: Mapping[str, datetime] = field(default_factory=dict)  # signal_id → primul ALLOW pentru el

    def help_request_allowed(self, signal: Signal) -> bool:
        owned = tuple(grant for grant in self.grants if grant.owner_id == signal.subject_id)
        if any(grant.id == signal.grant_id for grant in owned):
            return True
        decided = self.decided_at.get(signal.signal_id)
        return decided is not None and any(grant.created_at <= decided for grant in owned)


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


def recipient_rights(db: Session, recipient_id: str, signals: Iterable[Signal], now: datetime) -> RecipientRights:
    """Legăturile active, acordurile valide și momentele ALLOW din jurnal, pentru aceste semnale."""
    help_requests = tuple(signal for signal in signals if signal.type == SignalType.HELP_REQUEST.value)
    linked = frozenset(
        db.scalars(
            select(SupportLink.supported_id).where(
                SupportLink.helper_id == recipient_id, SupportLink.active.is_(True)
            )
        )
    )
    grants = tuple(
        GrantRef(id=grant.id, owner_id=grant.owner_id, created_at=grant.created_at)
        for grant in db.scalars(
            select(ConsentGrant).where(
                ConsentGrant.recipient_id == recipient_id,
                ConsentGrant.signal_type == SignalType.HELP_REQUEST.value,
            )
        )
        if grant_is_valid(grant, now)
    )
    decided: dict[str, datetime] = {}
    if help_requests:
        rows = db.execute(
            select(JournalEntry.signal_id, func.min(JournalEntry.created_at))
            .where(
                JournalEntry.owner_id.in_({signal.subject_id for signal in help_requests}),
                JournalEntry.signal_id.in_([signal.signal_id for signal in help_requests]),
                JournalEntry.recipient_id == recipient_id,
                JournalEntry.decision == GateDecision.ALLOW.value,
            )
            .group_by(JournalEntry.signal_id)
        )
        decided = {signal_id: when for signal_id, when in rows}
    return RecipientRights(linked_subjects=linked, grants=grants, decided_at=decided)


def may_receive(signal: Signal, subject: Member | None, recipient: Member, rights: RecipientRights) -> bool:
    """Regulile de citire pentru un destinatar care are deja o livrare ne-eșuată."""
    if subject is None or subject.id != signal.subject_id:
        return False
    if signal.type == SignalType.HELP_NOW.value:
        return subject.id in rights.linked_subjects
    if signal.type == SignalType.HELP_REQUEST.value:
        return rights.help_request_allowed(signal)
    if signal.type == SignalType.SHIELD_STATUS.value:
        return recipient.role == Role.ADULT.value and recipient.family_id == subject.family_id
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
    rights = recipient_rights(db, member.id, (signal,), now)
    return Access.RECIPIENT if may_receive(signal, subject, member, rights) else Access.LOST
