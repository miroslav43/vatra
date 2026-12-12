"""Minutele de YouTube de azi, adunate pe toate dispozitivele, pe ziua din fusul familiei."""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts_kids import KidEventKind
from app.db import Member
from app.db_kids import KidEvent
from app.kids.access import day_start, family_zone


def minutes_today(db: Session, kid: Member, now: datetime) -> int:
    """Minute întregi: 59 de secunde văzute înseamnă 0."""
    seconds = db.scalar(
        select(func.coalesce(func.sum(KidEvent.seconds), 0)).where(
            KidEvent.kid_id == kid.id,
            KidEvent.kind == KidEventKind.WATCH.value,
            KidEvent.at >= day_start(now, family_zone(db, kid)),
        )
    )
    return int(seconds or 0) // 60
