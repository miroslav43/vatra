"""Ce află Vatra Coordonator despre fiecare candidat: doar date din zona familiei, fără conținut.

Pentru fiecare om de sprijin permis de reguli: id, numele afișat, rolul, prioritatea legăturii,
de câte minute n-a mai fost activ (cel mai recent `devices.last_seen_at`), dacă are token de
notificări, câte cereri deschise are deja, dacă e disponibil acum (nu e în orele lui de liniște)
și ora la el („HH:MM”); plus ora locală a familiei (`families.time_zone`). Fusul exact și orele de
liniște nu pleacă la model. Fără numere de telefon, fără semnale anterioare, fără nimic din zona privată.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import asdict, dataclass
from datetime import datetime
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.contracts import IncidentState
from app.db import Device, Family, Incident, Member, SupportLink
from app.family.availability_store import helper_times

LOCAL_TIME_FORMAT = "%Y-%m-%d %H:%M (%A)"


@dataclass(frozen=True)
class CandidateProfile:
    id: str
    display_name: str
    role: str
    priority: int | None
    minutes_since_active: int | None  # None: niciun dispozitiv activ cunoscut
    has_push_token: bool
    open_requests: int
    available: bool  # nu e acum în orele lui de liniște
    local_time: str  # "HH:MM", ora la el

    def as_data(self) -> dict[str, Any]:
        return asdict(self)


def candidate_profiles(
    db: Session, subject_id: str, candidate_ids: Sequence[str], now: datetime
) -> tuple[CandidateProfile, ...]:
    """Profilurile, în ordinea primită (cea a priorității); un id necunoscut se sare."""
    ids = tuple(dict.fromkeys(candidate_ids))
    if not ids:
        return ()
    members = {
        row.id: row
        for row in db.execute(select(Member.id, Member.display_name, Member.role).where(Member.id.in_(ids)))
    }
    priorities = dict(
        db.execute(
            select(SupportLink.helper_id, SupportLink.priority).where(
                SupportLink.supported_id == subject_id, SupportLink.helper_id.in_(ids)
            )
        ).tuples().all()
    )
    devices = {
        row.member_id: row
        for row in db.execute(
            select(
                Device.member_id,
                func.max(Device.last_seen_at).label("last_seen"),
                func.bool_or(Device.push_token.is_not(None)).label("has_push"),
            )
            .where(Device.member_id.in_(ids), Device.revoked_at.is_(None))
            .group_by(Device.member_id)
        )
    }
    open_counts = dict(
        db.execute(
            select(Incident.assigned_helper_id, func.count())
            .where(Incident.assigned_helper_id.in_(ids), Incident.state != IncidentState.CLOSED.value)
            .group_by(Incident.assigned_helper_id)
        ).tuples().all()
    )
    times = helper_times(db, ids, now)
    return tuple(
        CandidateProfile(
            id=member_id,
            display_name=members[member_id].display_name,
            role=members[member_id].role,
            priority=priorities.get(member_id),
            minutes_since_active=_minutes_since(devices.get(member_id), now),
            has_push_token=bool(devices[member_id].has_push) if member_id in devices else False,
            open_requests=int(open_counts.get(member_id, 0)),
            available=not times[member_id].quiet_now,
            local_time=times[member_id].local_time,
        )
        for member_id in ids
        if member_id in members and member_id in times
    )


def family_local_time(db: Session, subject_id: str, now: datetime) -> str:
    """Ora locală a familiei titularului, de ex. „2026-12-12 23:14 (Saturday)”."""
    time_zone = db.scalar(
        select(Family.time_zone).join(Member, Member.family_id == Family.id).where(Member.id == subject_id)
    )
    try:
        zone = ZoneInfo(time_zone or "UTC")
    except (ZoneInfoNotFoundError, ValueError):
        zone = ZoneInfo("UTC")
    return now.astimezone(zone).strftime(LOCAL_TIME_FORMAT)


def _minutes_since(row: Any, now: datetime) -> int | None:
    last_seen = getattr(row, "last_seen", None) if row is not None else None
    if last_seen is None:
        return None
    return max(0, int((now - last_seen).total_seconds() // 60))
