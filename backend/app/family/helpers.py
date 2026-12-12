"""Oamenii de sprijin și numele afișate ale membrilor."""

from __future__ import annotations

from collections.abc import Iterable
from dataclasses import dataclass

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import Member, SupportLink


@dataclass(frozen=True)
class HelperRef:
    id: str
    display_name: str
    priority: int


def active_helpers(db: Session, supported_id: str) -> tuple[HelperRef, ...]:
    """Legăturile active ale celui sprijinit, ordonate după prioritate (1 = primul)."""
    rows = db.execute(
        select(Member.id, Member.display_name, SupportLink.priority)
        .join(SupportLink, SupportLink.helper_id == Member.id)
        .where(SupportLink.supported_id == supported_id, SupportLink.active.is_(True))
        .order_by(SupportLink.priority, Member.display_name, Member.id)
    )
    return tuple(HelperRef(id=r.id, display_name=r.display_name, priority=r.priority) for r in rows)


def member_names(db: Session, member_ids: Iterable[str]) -> dict[str, str]:
    ids = tuple(dict.fromkeys(member_ids))
    if not ids:
        return {}
    rows = db.execute(select(Member.id, Member.display_name).where(Member.id.in_(ids)))
    return {row.id: row.display_name for row in rows}


def names_in_order(db: Session, member_ids: Iterable[str]) -> tuple[str, ...]:
    ordered = tuple(member_ids)
    names = member_names(db, ordered)
    return tuple(names[member_id] for member_id in ordered if member_id in names)


def order_by_priority(db: Session, supported_id: str, member_ids: Iterable[str]) -> tuple[str, ...]:
    """Ordonează destinatarii după prioritatea legăturii; cei fără legătură (ex. adulții) la final."""
    rank = {helper.id: index for index, helper in enumerate(active_helpers(db, supported_id))}
    unique = tuple(dict.fromkeys(member_ids))
    return tuple(sorted(unique, key=lambda member_id: (rank.get(member_id, len(rank)), member_id)))
