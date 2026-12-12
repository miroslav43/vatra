"""Al doilea tutore: un tutore propune, celălalt citește acordul și acceptă singur. Fără commit.

Cât așteaptă, omul propus nu vede nimic din zona copilului. O propunere nu mai e bună dacă cel care a făcut-o nu
mai e tutore.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import delete, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session, aliased

from app.contracts import PersonRef, Role
from app.contracts_kids import GuardianOfferOut
from app.db import Member
from app.db_kids import KidGuardian, KidGuardianOffer, KidSettings
from app.family import errors
from app.family.push import FamilyPush, notify_members
from app.kids.access import KidAccess, guardian_ids, lock_guardians, lock_kid

log = logging.getLogger("vatra.kids.guardian_offers")

_NO_ADULT = "Nu am găsit acest adult în familia ta."
_ADULTS_ONLY = "Doar un adult al familiei poate fi tutore."
_NO_OFFER = "Propunerea nu mai e valabilă. Cere-i tutorelui să ți-o trimită din nou."


def offer(db: Session, access: KidAccess, member_id: str, now: datetime) -> None:
    """Dacă e deja tutore sau deja propus, nu se schimbă nimic și nu pleacă altă notificare."""
    current = lock_guardians(db, access)
    member = db.get(Member, member_id)
    if member is None or member.family_id != access.kid.family_id:
        raise errors.not_found(_NO_ADULT)
    if member.role != Role.ADULT.value:
        raise errors.invalid(_ADULTS_ONLY)
    if member.id in current:
        return
    created = db.scalar(
        insert(KidGuardianOffer)
        .values(kid_id=access.kid.id, member_id=member.id, offered_by=access.caller.id, created_at=now)
        .on_conflict_do_nothing()
        .returning(KidGuardianOffer.member_id)
    )
    if created is None:
        return
    notify_members(db, [member.id], FamilyPush.KID_OFFER, now)
    log.info("kids.guardian_offered kid_id=%s member_id=%s by=%s", access.kid.id, member.id, access.caller.id)


def pending(db: Session, kid_id: str) -> list[PersonRef]:
    """Cine a fost propus și n-a răspuns încă."""
    members = db.scalars(
        select(Member)
        .join(KidGuardianOffer, KidGuardianOffer.member_id == Member.id)
        .where(KidGuardianOffer.kid_id == kid_id)
        .order_by(KidGuardianOffer.created_at, Member.id)
    )
    return [PersonRef(id=member.id, display_name=member.display_name) for member in members]


def for_member(db: Session, member: Member) -> list[GuardianOfferOut]:
    kid, offered_by = aliased(Member), aliased(Member)
    rows = db.execute(
        select(kid.id, kid.display_name, offered_by.display_name, KidGuardianOffer.created_at)
        .join(kid, kid.id == KidGuardianOffer.kid_id)
        .join(offered_by, offered_by.id == KidGuardianOffer.offered_by)
        .where(KidGuardianOffer.member_id == member.id, kid.family_id == member.family_id)
        .order_by(KidGuardianOffer.created_at, kid.id)
    )
    return [
        GuardianOfferOut(kid=PersonRef(id=kid_id, display_name=kid_name), offered_by=by_name, created_at=created_at)
        for kid_id, kid_name, by_name, created_at in rows
    ]


def accept(
    db: Session, caller: Member, kid_id: str, consent_version: int, now: datetime
) -> tuple[Member, KidSettings]:
    """Devin tutore; ceilalți tutori află."""
    if caller.role != Role.ADULT.value:
        raise errors.forbidden(_ADULTS_ONLY)
    kid = lock_kid(db, kid_id)
    settings = db.get(KidSettings, kid_id)
    found = db.get(KidGuardianOffer, (kid_id, caller.id))
    current = guardian_ids(db, kid_id)
    if kid is None or settings is None or found is None or found.offered_by not in current:
        raise errors.not_found(_NO_OFFER)
    db.delete(found)
    if caller.id not in current:
        db.add(KidGuardian(kid_id=kid_id, guardian_id=caller.id, consent_version=consent_version, created_at=now))
        notify_members(db, current, FamilyPush.KID_GUARDIANS, now)
    db.flush()
    log.info("kids.guardian_accepted kid_id=%s member_id=%s", kid_id, caller.id)
    return kid, settings


def withdraw(db: Session, kid_id: str, member_id: str) -> bool:
    """Retrasă de tutore sau refuzată de cel propus; False dacă nu era nicio propunere."""
    gone = db.scalar(
        delete(KidGuardianOffer)
        .where(KidGuardianOffer.kid_id == kid_id, KidGuardianOffer.member_id == member_id)
        .returning(KidGuardianOffer.member_id)
    )
    return gone is not None


def forget_made_by(db: Session, kid_id: str, guardian_id: str) -> None:
    """Cine nu mai e tutore nu mai lasă propuneri în urmă."""
    db.execute(
        delete(KidGuardianOffer).where(
            KidGuardianOffer.kid_id == kid_id, KidGuardianOffer.offered_by == guardian_id
        )
    )
