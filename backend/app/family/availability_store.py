"""Disponibilitatea în bază: citirea și scrierea setării, ordinea candidaților, amânarea notificărilor.

Regula însăși (pură) e în `availability.py`. Fără rând în `availability`, omul are fusul familiei
și nicio oră de liniște. Funcțiile nu fac commit. Logurile: doar id-uri și numere, niciodată fusul.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts_availability import AvailabilityOut, AvailabilityUpdate
from app.db import Family, Member
from app.db_availability import Availability as AvailabilityRow
from app.family import errors
from app.family.availability import (
    Availability,
    AvailabilityError,
    clock_text,
    from_row,
    is_available,
    local_time,
    order_available_first,
    parse_setting,
    quiet_ends_at,
)

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class HelperTime:
    local_time: str
    quiet_now: bool


def load_settings(db: Session, member_ids: Iterable[str]) -> dict[str, Availability]:
    """Setarea fiecărui membru: rândul lui sau, fără rând, fusul familiei fără ore de liniște."""
    ids = tuple(dict.fromkeys(member_ids))
    if not ids:
        return {}
    rows = db.execute(
        select(Member.id, Family.time_zone, AvailabilityRow.time_zone, AvailabilityRow.quiet_from, AvailabilityRow.quiet_to)
        .join(Family, Family.id == Member.family_id)
        .outerjoin(AvailabilityRow, AvailabilityRow.member_id == Member.id)
        .where(Member.id.in_(ids))
    ).tuples()
    return {
        member_id: from_row(own_zone or family_zone, quiet_from, quiet_to)
        for member_id, family_zone, own_zone, quiet_from, quiet_to in rows
    }


def member_time_zone(db: Session, member_id: str) -> str:
    """Fusul omului: al lui, dacă l-a ales, altfel al familiei."""
    return load_settings(db, (member_id,)).get(member_id, from_row(None, None, None)).time_zone


def get_availability(db: Session, member: Member, now: datetime) -> AvailabilityOut:
    row = db.get(AvailabilityRow, member.id)
    setting = load_settings(db, (member.id,)).get(member.id, from_row(None, None, None))
    return _out(setting, configured=row is not None, updated_at=row.updated_at if row else None, now=now)


def set_availability(db: Session, member: Member, body: AvailabilityUpdate, now: datetime) -> AvailabilityOut:
    """Scrie setarea omului (doar a lui); 422 cu mesaj în română dacă nu e validă."""
    try:
        setting = parse_setting(body.time_zone, body.quiet_from, body.quiet_to)
    except AvailabilityError as exc:
        raise errors.invalid(str(exc)) from None
    values = {
        "time_zone": setting.time_zone,
        "quiet_from": clock_text(setting.quiet_from),
        "quiet_to": clock_text(setting.quiet_to),
        "updated_at": now,
    }
    db.execute(
        insert(AvailabilityRow)
        .values(member_id=member.id, **values)
        .on_conflict_do_update(index_elements=[AvailabilityRow.member_id], set_=values)
    )
    log.info("availability.set member_id=%s quiet_hours=%s", member.id, setting.has_quiet_hours)
    return _out(setting, configured=True, updated_at=now, now=now)


def order_by_availability(db: Session, candidate_ids: Iterable[str], now: datetime) -> tuple[str, ...]:
    """Candidații pentru HELP_REQUEST: întâi cei disponibili acum, apoi cei în ore de liniște,
    fiecare grup în ordinea priorității (cea primită). Nimeni nu e exclus."""
    ids = tuple(dict.fromkeys(candidate_ids))
    ordered = order_available_first(ids, load_settings(db, ids), now)
    if ordered != ids:
        log.info("availability.reordered candidates=%d first=%s", len(ids), ordered[0])
    return ordered


def preferred_candidates(db: Session, candidate_ids: Iterable[str], now: datetime) -> tuple[str, ...]:
    """Dintre cine poate alege Coordonatorul (spec: candidații dați de reguli, inclusiv
    disponibilitatea): cei disponibili acum, dacă există cel puțin unul; altfel toți, ca cererea
    să ajungă oricum la cineva. Ordinea e cea din `order_by_availability`."""
    ordered = order_by_availability(db, candidate_ids, now)
    settings = load_settings(db, ordered)
    available = tuple(i for i in ordered if i not in settings or is_available(settings[i], now))
    return available or ordered


def quiet_push_times(db: Session, member_ids: Iterable[str], now: datetime) -> dict[str, datetime]:
    """Pentru cei aflați acum în ore de liniște: când se termină (acolo se mută notificarea)."""
    settings = load_settings(db, member_ids)
    ends = {member_id: quiet_ends_at(setting, now) for member_id, setting in settings.items()}
    return {member_id: end for member_id, end in ends.items() if end is not None}


def helper_times(db: Session, member_ids: Iterable[str], now: datetime) -> dict[str, HelperTime]:
    """Ora la fiecare om și dacă e în orele de liniște (pentru „Oamenii mei de sprijin”)."""
    return {
        member_id: HelperTime(local_time=local_time(setting, now), quiet_now=not is_available(setting, now))
        for member_id, setting in load_settings(db, member_ids).items()
    }


def _out(setting: Availability, *, configured: bool, updated_at: datetime | None, now: datetime) -> AvailabilityOut:
    return AvailabilityOut(
        time_zone=setting.time_zone,
        quiet_from=clock_text(setting.quiet_from),
        quiet_to=clock_text(setting.quiet_to),
        configured=configured,
        local_time=local_time(setting, now),
        quiet_now=not is_available(setting, now),
        updated_at=updated_at,
    )
