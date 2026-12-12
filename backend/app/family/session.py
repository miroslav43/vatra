"""Răspunsul cu care un dispozitiv intră în familie: același la invitație, la contul propriu și la familia nouă."""

from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts import AcceptResponse, FamilyOut, MemberOut, PersonRef, Role
from app.db import Family, Member, SupportLink


def member_out(member: Member) -> MemberOut:
    return MemberOut(
        id=member.id, display_name=member.display_name, role=Role(member.role), is_minor=member.is_minor
    )


def accept_response(
    db: Session, member: Member, family: Family, token: str, *, with_people: bool = True
) -> AcceptResponse:
    """`with_people=False` pentru un TV sau o extensie: nu au nevoie de oamenii de sprijin."""
    return AcceptResponse(
        device_token=token,
        member=member_out(member),
        family=FamilyOut(id=family.id, name=family.name),
        helpers=helpers_of(db, member.id) if with_people else [],
        supported=supported_by(db, member.id) if with_people else [],
    )


def helpers_of(db: Session, member_id: str) -> list[PersonRef]:
    rows = db.execute(
        select(Member.id, Member.display_name)
        .join(SupportLink, SupportLink.helper_id == Member.id)
        .where(SupportLink.supported_id == member_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name)
    )
    return [PersonRef(id=row.id, display_name=row.display_name) for row in rows]


def supported_by(db: Session, member_id: str) -> list[PersonRef]:
    rows = db.execute(
        select(Member.id, Member.display_name)
        .join(SupportLink, SupportLink.supported_id == Member.id)
        .where(SupportLink.helper_id == member_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name)
    )
    return [PersonRef(id=row.id, display_name=row.display_name) for row in rows]
