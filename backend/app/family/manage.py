"""„Familia mea”: invitațiile trimise, numele și rolul meu, ieșirea din familie. Fără commit.

Nimeni nu poate fi dat afară pe ascuns: un adult scoate doar un profil care n-a mai fost folosit de 7 zile
(telefon pierdut, om intrat de două ori). Ce ține de copii verifică `kids/leaving.py`, chemat de rută.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import delete, func, or_, select, update
from sqlalchemy.orm import Session

from app.contracts import IncidentState, Role
from app.contracts_family import InviteItem
from app.db import Device, Family, Incident, Invite, JournalEntry, Member, Signal
from app.db_plans import Plan
from app.family import errors
from app.family.membership import clean_name

log = logging.getLogger(__name__)

INACTIVE_AFTER = timedelta(days=7)

_ONLY_ADULTS = "Doar un adult din această familie poate face asta."
_NO_INVITE = "Invitația nu mai există. Poate a fost folosită între timp."
_NO_MEMBER = "Nu am găsit acest om în familia ta."
_BAD_ROLE = "Poți alege doar între „adult” și „bunic”."
_LAST_ADULT = "Ești singurul adult din familie. Invită întâi alt adult."
_SELF = "Pentru tine, folosește „Ies din familie”."
_IS_KID = "Pe un copil îl scoate tutorele lui, din „Copiii mei”."
_ACTIVE = "Omul acesta a folosit Vatra în ultimele 7 zile. Poate ieși singur, din setările lui."
_OPEN_INCIDENT = "E o cerere de ajutor deschisă. Închideți-o întâi."


# ------------------------------------------------------------- invitațiile


def list_invites(db: Session, member: Member, family_id: str, now: datetime) -> list[InviteItem]:
    """Cele încă bune, pentru un om nou. Codurile legate de un membru existent nu se arată nimănui."""
    require_adult_of(member, family_id)
    rows = db.scalars(
        select(Invite)
        .where(
            Invite.family_id == family_id,
            Invite.member_id.is_(None),
            or_(Invite.expires_at.is_(None), Invite.expires_at > now),
            or_(Invite.max_uses.is_(None), Invite.uses < Invite.max_uses),
        )
        .order_by(Invite.expires_at, Invite.code)
    )
    return [
        InviteItem(code=row.code, role=Role(row.role), display_name=row.display_name, expires_at=row.expires_at)
        for row in rows
    ]


def cancel_invite(db: Session, member: Member, family_id: str, code: str) -> None:
    require_adult_of(member, family_id)
    gone = db.scalar(
        delete(Invite)
        .where(Invite.code == code.strip().upper(), Invite.family_id == family_id, Invite.member_id.is_(None))
        .returning(Invite.family_id)
    )
    if gone is None:
        raise errors.not_found(_NO_INVITE)
    log.info("invite.cancelled family_id=%s by=%s", family_id, member.id)


# ------------------------------------------------------------- eu


def rename(member: Member, display_name: str) -> None:
    member.display_name = clean_name(display_name)
    log.info("member.renamed member_id=%s", member.id)


def change_role(db: Session, member: Member, role: Role) -> None:
    if member.is_minor or role not in (Role.ADULT, Role.ELDER):
        raise errors.invalid(_BAD_ROLE)
    if role.value == member.role:
        return
    if role is Role.ELDER:
        _lock_family(db, member.family_id)
        if not _other_adults(db, member):
            raise errors.conflict(_LAST_ADULT)
    member.role = role.value
    db.flush()
    log.info("member.role_changed member_id=%s role=%s", member.id, role.value)


def leave(db: Session, member: Member) -> None:
    """Șterge profilul meu, cu tot ce ține de el. Ultimul om ia cu el și familia."""
    _lock_family(db, member.family_id)
    others = db.scalar(
        select(func.count(Member.id)).where(Member.family_id == member.family_id, Member.id != member.id)
    )
    if others and member.role == Role.ADULT.value and not _other_adults(db, member):
        raise errors.conflict(_LAST_ADULT)
    _delete(db, member)
    if not others:
        db.execute(delete(Family).where(Family.id == member.family_id))
    log.info("member.left member_id=%s family_deleted=%d", member.id, not others)


# ------------------------------------------------------------- alt om


def removable(db: Session, caller: Member, member_id: str, now: datetime) -> Member:
    """Omul pe care îl pot scoate, după toate verificările."""
    if caller.role != Role.ADULT.value:
        raise errors.forbidden(_ONLY_ADULTS)
    member = db.get(Member, member_id)
    if member is None or member.family_id != caller.family_id:
        raise errors.not_found(_NO_MEMBER)
    if member.id == caller.id:
        raise errors.conflict(_SELF)
    if member.is_minor:
        raise errors.conflict(_IS_KID)
    active = db.scalar(
        select(Device.id)
        .where(
            Device.member_id == member.id,
            Device.revoked_at.is_(None),
            func.coalesce(Device.last_seen_at, Device.created_at) > now - INACTIVE_AFTER,
        )
        .limit(1)
    )
    if active is not None:
        raise errors.conflict(_ACTIVE)
    return member


def remove(db: Session, caller: Member, member: Member) -> None:
    _delete(db, member)
    log.info("member.removed member_id=%s by=%s", member.id, caller.id)


# ----------------------------------------------------------------- ajutoare


def require_adult_of(member: Member, family_id: str) -> None:
    if member.family_id != family_id or member.role != Role.ADULT.value:
        raise errors.forbidden(_ONLY_ADULTS)


def _lock_family(db: Session, family_id: str) -> None:
    """Doi adulți care ies deodată nu trec amândoi de „ultimul adult”."""
    db.execute(select(Family.id).where(Family.id == family_id).with_for_update(key_share=True))


def _other_adults(db: Session, member: Member) -> int:
    return (
        db.scalar(
            select(func.count(Member.id)).where(
                Member.family_id == member.family_id, Member.role == Role.ADULT.value, Member.id != member.id
            )
        )
        or 0
    )


def _delete(db: Session, member: Member) -> None:
    """Rândurile omului pleacă în cascadă; jurnalul celorlalți rămâne, fără numele lui."""
    open_incident = db.scalar(
        select(Incident.id)
        .join(Signal, Signal.signal_id == Incident.signal_id)
        .where(
            Incident.state != IncidentState.CLOSED.value,
            or_(Incident.assigned_helper_id == member.id, Signal.subject_id == member.id),
        )
        .limit(1)
    )
    if open_incident is not None:
        raise errors.conflict(_OPEN_INCIDENT)
    db.execute(update(JournalEntry).where(JournalEntry.recipient_id == member.id).values(recipient_id=None))
    db.execute(update(Plan).where(Plan.ended_by == member.id).values(ended_by=None))
    db.execute(delete(Member).where(Member.id == member.id))
