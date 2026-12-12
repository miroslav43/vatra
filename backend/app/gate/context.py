"""Contextul porții: din zona familiei încarcă doar consimțămintele, legăturile și rolurile.

Fără nume, fără semnale anterioare, nimic din zona privată (regula 10). Totul imuabil,
ca `evaluate()` să rămână o funcție pură.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts import Role
from app.db import ConsentGrant, Member, SupportLink


@dataclass(frozen=True)
class MemberInfo:
    id: str
    family_id: str
    role: str
    is_minor: bool

    @property
    def minor(self) -> bool:
        return self.is_minor or self.role == Role.MINOR.value


@dataclass(frozen=True)
class GrantInfo:
    id: str
    owner_id: str
    recipient_id: str
    signal_type: str
    auto_send: bool
    version: int
    expires_at: datetime | None
    revoked_at: datetime | None

    def active_at(self, now: datetime) -> bool:
        if self.revoked_at is not None:
            return False
        return self.expires_at is None or self.expires_at > now


@dataclass(frozen=True)
class GateContext:
    subject: MemberInfo | None
    helpers: tuple[str, ...] = ()        # legăturile active, după prioritate
    grants: tuple[GrantInfo, ...] = ()   # consimțămintele în care subiectul este titular
    adults: tuple[str, ...] = ()         # membrii ADULT ai familiei subiectului, fără el
    supported: tuple[str, ...] = ()      # cei pe care subiectul îi sprijină (legături active)
    family: tuple[str, ...] = ()         # toți membrii familiei subiectului, fără el

    def linked(self, member_id: str) -> bool:
        """Legătură activă în oricare sens, cu un membru din aceeași familie (PROPOSAL)."""
        return member_id in self.family and (member_id in self.helpers or member_id in self.supported)

    def grant(self, grant_id: str) -> GrantInfo | None:
        return next((g for g in self.grants if g.id == grant_id), None)

    def grants_for(self, recipient_id: str, signal_type: str) -> tuple[GrantInfo, ...]:
        return tuple(
            g for g in self.grants if g.recipient_id == recipient_id and g.signal_type == signal_type
        )


EMPTY_CONTEXT = GateContext(subject=None)


def load_context(db: Session, subject_id: str | None) -> GateContext:
    if not subject_id:
        return EMPTY_CONTEXT
    member = db.get(Member, subject_id)
    if member is None:
        return EMPTY_CONTEXT
    subject = MemberInfo(
        id=member.id, family_id=member.family_id, role=member.role, is_minor=member.is_minor
    )
    helpers = tuple(
        db.scalars(
            select(SupportLink.helper_id)
            .where(SupportLink.supported_id == subject.id, SupportLink.active.is_(True))
            .order_by(SupportLink.priority, SupportLink.helper_id)
        )
    )
    grants = tuple(
        GrantInfo(
            id=g.id,
            owner_id=g.owner_id,
            recipient_id=g.recipient_id,
            signal_type=g.signal_type,
            auto_send=g.auto_send,
            version=g.version,
            expires_at=g.expires_at,
            revoked_at=g.revoked_at,
        )
        for g in db.scalars(
            select(ConsentGrant).where(ConsentGrant.owner_id == subject.id).order_by(ConsentGrant.created_at)
        )
    )
    adults = tuple(
        db.scalars(
            select(Member.id)
            .where(
                Member.family_id == subject.family_id,
                Member.role == Role.ADULT.value,
                Member.id != subject.id,
            )
            .order_by(Member.created_at, Member.id)
        )
    )
    supported = tuple(
        db.scalars(
            select(SupportLink.supported_id)
            .where(SupportLink.helper_id == subject.id, SupportLink.active.is_(True))
            .order_by(SupportLink.supported_id)
        )
    )
    family = tuple(
        db.scalars(
            select(Member.id)
            .where(Member.family_id == subject.family_id, Member.id != subject.id)
            .order_by(Member.created_at, Member.id)
        )
    )
    return GateContext(
        subject=subject, helpers=helpers, grants=grants, adults=adults, supported=supported, family=family
    )
