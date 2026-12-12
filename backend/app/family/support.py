"""Familia mea și oamenii mei de sprijin (principiul 5: fiecare își alege singur).

`set_helpers` scrie doar legăturile în care membrul este cel sprijinit (`supported_id = eu`):
activează, dezactivează și reordonează, fără să șteargă rânduri (istoricul rămâne). Cine iese
din listă își pierde acordurile active către el, cu aceeași revocare ca `PUT /me/consents`, iar
cererile „Ajutor acum” încă nevăzute de el trec și ele pe FAILED (PUSH → CANCELLED). La citire,
`family.access` cere oricum legătura activă pentru HELP_NOW (și pentru cele deja văzute).

Ordinea blocărilor: Member (eu, FOR NO KEY UPDATE) → SupportLink → ConsentGrant → Outbox → Delivery.
Funcțiile nu fac commit.
"""

from __future__ import annotations

import logging
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts import MAX_HELPERS, FamilyDetail, MemberOut, PersonRef, Role, SignalType
from app.contracts_availability import HelperRef, MyFamilyWithTimes
from app.db import Family, Member, SupportLink, utcnow
from app.family import errors
from app.family.availability_store import helper_times
from app.family.connection_signals import cancel_on_unlink
from app.family.consents import revoke_grants_to
from app.family.deliveries import cancel_unseen
from app.family.helpers import active_helpers

log = logging.getLogger(__name__)

_TOO_MANY = f"Poți alege cel mult {MAX_HELPERS} oameni de sprijin."
_DUPLICATE = "Ai ales același om de două ori. Fiecare apare o singură dată în listă."
_SELF = "Nu poți fi propriul tău om de sprijin. Alege pe altcineva din familie."
_NOT_IN_FAMILY = "Nu am găsit acest om în familia ta."
_NO_FAMILY = "Familia ta nu mai există."


def my_family(db: Session, member: Member) -> MyFamilyWithTimes:
    """Familia membrului, toți membrii ei și legăturile lui active (ca la `accept`).

    Fiecare om de sprijin vine cu ora la el (`local_time`) și dacă e acum în orele lui de liniște
    (`quiet_now`): doar atât, fără fusul exact sau orele alese.
    """
    family = db.get(Family, member.family_id)
    if family is None:
        raise errors.not_found(_NO_FAMILY)
    members = db.scalars(
        select(Member).where(Member.family_id == family.id).order_by(Member.created_at, Member.id)
    )
    return MyFamilyWithTimes(
        family=FamilyDetail(id=family.id, name=family.name, time_zone=family.time_zone),
        members=[_member_out(row) for row in members],
        helpers=_helpers_with_times(db, member.id),
        supported=_supported_refs(db, member.id),
    )


def set_helpers(db: Session, member: Member, helper_ids: Sequence[str], now: datetime) -> list[PersonRef]:
    """Oamenii de sprijin ai lui `member`, în ordinea dată (1 = primul anunțat)."""
    ordered = tuple(helper_ids)
    _validate_shape(member, ordered)
    # Serializează două PUT-uri ale aceluiași om, fără să blocheze inserările care îl referă (FK).
    db.execute(select(Member.id).where(Member.id == member.id).with_for_update(key_share=True))
    existing = {
        row.helper_id: row.active
        for row in db.execute(
            select(SupportLink.helper_id, SupportLink.active)
            .where(SupportLink.supported_id == member.id)
            .with_for_update()
        )
    }
    _require_same_family(db, member, ordered)

    for priority, helper_id in enumerate(ordered, start=1):
        statement = insert(SupportLink).values(
            supported_id=member.id, helper_id=helper_id, priority=priority, active=True
        )
        db.execute(
            statement.on_conflict_do_update(
                index_elements=[SupportLink.supported_id, SupportLink.helper_id],
                set_={"priority": priority, "active": True},
            )
        )
    removed = tuple(helper_id for helper_id, active in existing.items() if active and helper_id not in ordered)
    if removed:
        db.execute(
            update(SupportLink)
            .where(SupportLink.supported_id == member.id, SupportLink.helper_id.in_(removed))
            .values(active=False)
        )
    revoked = revoke_grants_to(db, member.id, removed, now)
    # și cele deja văzute: adăugat din nou, omul de sprijin nu redeschide cererile vechi
    help_now_failed = cancel_unseen(
        db,
        subject_id=member.id,
        signal_type=SignalType.HELP_NOW.value,
        recipient_ids=removed,
        now=now,
        include_seen=True,
    )
    # PROPOSAL / ALL_GOOD (coloana „Țintă”): la fel, și văzute; vezi family/connection_signals.py
    family_failed = cancel_on_unlink(db, member.id, removed, now)
    log.info(
        "support.helpers_set member_id=%s helpers=%d removed=%d grants_revoked=%d help_now_failed=%d "
        "family_failed=%d",
        member.id,
        len(ordered),
        len(removed),
        revoked,
        len(help_now_failed),
        family_failed,
    )
    return _helper_refs(db, member.id)


def _validate_shape(member: Member, ordered: tuple[str, ...]) -> None:
    if len(ordered) > MAX_HELPERS:
        raise errors.invalid(_TOO_MANY)
    if len(set(ordered)) != len(ordered):
        raise errors.invalid(_DUPLICATE)
    if member.id in ordered:
        raise errors.invalid(_SELF)


def _require_same_family(db: Session, member: Member, ordered: tuple[str, ...]) -> None:
    """Toți oamenii aleși sunt din familia mea; un id străin sau inexistent dă același 404."""
    if not ordered:
        return
    found = set(
        db.scalars(select(Member.id).where(Member.id.in_(ordered), Member.family_id == member.family_id))
    )
    if found != set(ordered):
        raise errors.not_found(_NOT_IN_FAMILY)


def _helper_refs(db: Session, member_id: str) -> list[PersonRef]:
    return [PersonRef(id=helper.id, display_name=helper.display_name) for helper in active_helpers(db, member_id)]


def _helpers_with_times(db: Session, member_id: str) -> list[HelperRef]:
    helpers = active_helpers(db, member_id)
    times = helper_times(db, (helper.id for helper in helpers), utcnow())
    return [
        HelperRef(
            id=helper.id,
            display_name=helper.display_name,
            local_time=times[helper.id].local_time if helper.id in times else None,
            quiet_now=times[helper.id].quiet_now if helper.id in times else None,
        )
        for helper in helpers
    ]


def _supported_refs(db: Session, member_id: str) -> list[PersonRef]:
    rows = db.execute(
        select(Member.id, Member.display_name)
        .join(SupportLink, SupportLink.supported_id == Member.id)
        .where(SupportLink.helper_id == member_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name, Member.id)
    )
    return [PersonRef(id=row.id, display_name=row.display_name) for row in rows]


def _member_out(member: Member) -> MemberOut:
    return MemberOut(
        id=member.id,
        display_name=member.display_name,
        role=Role(member.role),
        is_minor=member.is_minor,
    )
