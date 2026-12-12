"""Cele două profiluri, pentru tutori: cel scris de părinte, cel făcut de AI și „Unde diferă”."""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts_agent import KidProfilesOut, ParentProfile, ParentProfileOut
from app.db import Member
from app.db_agent import KidParentProfile
from app.db_phone import KidApp
from app.kids import profile_store
from app.kids.access import KidAccess
from app.kids.agent import compare
from app.kids.agent.context import latest_profile, parent_row
from app.kids.phone import apps

log = logging.getLogger("vatra.kids.agent")


def save_parent(db: Session, access: KidAccess, body: ParentProfile, now: datetime) -> None:
    """Un profil nou schimbă ce se potrivește: aplicațiile hotărâte de agent se verifică din nou, după el."""
    values = {"content": body.model_dump(mode="json"), "updated_by": access.caller.id, "updated_at": now}
    db.execute(
        insert(KidParentProfile)
        .values(kid_id=access.kid.id, **values)
        .on_conflict_do_update(index_elements=[KidParentProfile.kid_id], set_=values)
    )
    apps.recheck(db, KidApp.kid_id == access.kid.id)
    log.info("kids.parent_profile_saved kid_id=%s by=%s", access.kid.id, access.caller.id)


def profiles_out(db: Session, access: KidAccess) -> KidProfilesOut:
    parent, observed = parent_row(db, access.kid.id), latest_profile(db, access.kid.id)
    author = db.get(Member, parent.updated_by) if parent is not None and parent.updated_by else None
    return KidProfilesOut(
        parent=ParentProfileOut(
            profile=ParentProfile.model_validate(parent.content),
            updated_at=parent.updated_at,
            updated_by=author.display_name if author else None,
        )
        if parent is not None
        else None,
        ai=profile_store.profile_out(db, observed, access.settings) if observed is not None else None,
        compare=compare.current(db, access.kid.id),
    )
