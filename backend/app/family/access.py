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
- `PROPOSAL` (coloana „Țintă”): doar cât legătura dintre titular și destinatar e activă, în oricare
  sens, în aceeași familie.
- `ALL_GOOD` (coloana „Țintă”): doar cât acordul ALL_GOOD sub care a plecat e valid: un acord al
  titularului către destinatar, valid acum și creat înainte de intrarea ALLOW din jurnal. Revocat,
  rezumatul nu se mai vede; un acord nou nu redeschide rezumatele vechi.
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


# Semnalele citite sub un acord: momentul ALLOW din jurnal decide care acord contează.
_DECIDED_BY_JOURNAL: tuple[str, ...] = (SignalType.HELP_REQUEST.value, SignalType.ALL_GOOD.value)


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
    own_helpers: frozenset[str] = frozenset()           # oamenii lui de sprijin activi (PROPOSAL, celălalt sens)
    all_good_grants: tuple[GrantRef, ...] = ()          # acordurile ALL_GOOD valide acum către el

    def help_request_allowed(self, signal: Signal) -> bool:
        owned = tuple(grant for grant in self.grants if grant.owner_id == signal.subject_id)
        if any(grant.id == signal.grant_id for grant in owned):
            return True
        decided = self.decided_at.get(signal.signal_id)
        return decided is not None and any(grant.created_at <= decided for grant in owned)

    def proposal_allowed(self, signal: Signal) -> bool:
        """O legătură `support_links` ACTIVĂ ACUM între titular și destinatar, în oricare sens.

        `linked_subjects`: titularul îl are acum pe destinatar om de sprijin activ; `own_helpers`:
        destinatarul îl are acum pe titular om de sprijin activ. Ambele se recitesc la fiecare
        citire, deci o legătură scoasă oprește citirea imediat. Familia o verifică `may_receive`;
        o livrare FAILED (legătura scoasă, `cancel_on_unlink`) oprește citirea chiar dacă
        legătura e refăcută (`signal_access` cere o livrare ne-eșuată).
        """
        subject_id = signal.subject_id
        return subject_id in self.linked_subjects or subject_id in self.own_helpers

    def all_good_allowed(self, signal: Signal) -> bool:
        """Un acord ALL_GOOD valid acum, creat înainte ca poarta să-i fi trimis rezumatul."""
        decided = self.decided_at.get(signal.signal_id)
        return decided is not None and any(
            grant.owner_id == signal.subject_id and grant.created_at <= decided for grant in self.all_good_grants
        )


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
    with_grants = tuple(signal for signal in signals if signal.type in _DECIDED_BY_JOURNAL)
    linked = frozenset(
        db.scalars(
            select(SupportLink.supported_id).where(
                SupportLink.helper_id == recipient_id, SupportLink.active.is_(True)
            )
        )
    )
    own_helpers = frozenset(
        db.scalars(
            select(SupportLink.helper_id).where(
                SupportLink.supported_id == recipient_id, SupportLink.active.is_(True)
            )
        )
    )
    valid = tuple(
        grant
        for grant in db.scalars(
            select(ConsentGrant).where(
                ConsentGrant.recipient_id == recipient_id,
                ConsentGrant.signal_type.in_(_DECIDED_BY_JOURNAL),
            )
        )
        if grant_is_valid(grant, now)
    )
    decided: dict[str, datetime] = {}
    if with_grants:
        rows = db.execute(
            select(JournalEntry.signal_id, func.min(JournalEntry.created_at))
            .where(
                JournalEntry.owner_id.in_({signal.subject_id for signal in with_grants}),
                JournalEntry.signal_id.in_([signal.signal_id for signal in with_grants]),
                JournalEntry.recipient_id == recipient_id,
                JournalEntry.decision == GateDecision.ALLOW.value,
            )
            .group_by(JournalEntry.signal_id)
        )
        decided = {signal_id: when for signal_id, when in rows}
    return RecipientRights(
        linked_subjects=linked,
        grants=_refs(valid, SignalType.HELP_REQUEST),
        decided_at=decided,
        own_helpers=own_helpers,
        all_good_grants=_refs(valid, SignalType.ALL_GOOD),
    )


def _refs(grants: tuple[ConsentGrant, ...], signal_type: SignalType) -> tuple[GrantRef, ...]:
    return tuple(
        GrantRef(id=grant.id, owner_id=grant.owner_id, created_at=grant.created_at)
        for grant in grants
        if grant.signal_type == signal_type.value
    )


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
    if signal.type == SignalType.PROPOSAL.value:
        return recipient.family_id == subject.family_id and rights.proposal_allowed(signal)
    if signal.type == SignalType.ALL_GOOD.value:
        return rights.all_good_allowed(signal)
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
