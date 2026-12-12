"""Istoricul copilului pentru tutore: pe zile, în fusul familiei, cel mult HISTORY_DAYS.

WATCH e adunat pe (zi, video) sau, la un video fără date, pe (zi, temă): doar minutele. SITE și BLOCKED
sunt adunate pe (zi, țintă), iar căutările rămân rânduri separate. Nimic din conținut nu intră în log.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta

from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app.contracts_kids import (
    HistoryDay,
    HistoryItem,
    HistoryResponse,
    ItemOut,
    KidEventKind,
    SearchTheme,
    TargetKind,
)
from app.db import Member
from app.db_agent import KidAgentAction, KidProfileCompare
from app.db_kids import KidAlert, KidDevice, KidEvent, KidProfile
from app.db_phone import KidApp
from app.kids import youtube
from app.kids.access import family_zone
from app.kids.phone import usage
from app.kids.push import forget_pushes

log = logging.getLogger(__name__)

_SECONDS_PER_MINUTE = 60


@dataclass
class _Row:
    """Un rând în lucru: evenimentele vin de la cel mai nou la cel mai vechi, deci `at` e ultimul."""

    kind: KidEventKind
    at: datetime
    target: tuple[TargetKind, str] | None
    query: str | None
    device_id: str | None
    seconds: int = 0
    theme: SearchTheme | None = None


def _target(event: KidEvent) -> tuple[TargetKind, str] | None:
    if event.video_id:
        return TargetKind.VIDEO, event.video_id
    if event.domain:
        return TargetKind.SITE, event.domain
    return None


def _key(event: KidEvent) -> tuple[object, ...]:
    if event.kind == KidEventKind.SEARCH.value:
        return event.kind, event.seq
    return event.kind, _target(event) or event.topic


def _theme(event: KidEvent) -> SearchTheme | None:
    """Tema grea a unei căutări (în `topic`); la WATCH, `topic` e tema aleasă de tutore, nu una grea."""
    if event.kind != KidEventKind.SEARCH.value or event.topic not in SearchTheme:
        return None
    return SearchTheme(event.topic)


def _minutes(seconds: int) -> int:
    """Minute întregi; ceva văzut sub un minut apare ca 1, nu ca 0."""
    return max(1, seconds // _SECONDS_PER_MINUTE) if seconds > 0 else 0


def history(db: Session, kid: Member, days: int, now: datetime) -> HistoryResponse:
    """Cele mai noi zile întâi; zilele fără nimic lipsesc."""
    zone = family_zone(db, kid)
    first_day = now.astimezone(zone).date() - timedelta(days=days - 1)
    events = db.scalars(
        select(KidEvent)
        .where(KidEvent.kid_id == kid.id, KidEvent.at >= datetime.combine(first_day, time.min, tzinfo=zone))
        .order_by(KidEvent.at.desc(), KidEvent.seq.desc())
    )
    by_day: dict[date, dict[tuple[object, ...], _Row]] = {}
    for event in events:
        rows = by_day.setdefault(event.at.astimezone(zone).date(), {})
        row = rows.setdefault(
            _key(event),
            _Row(KidEventKind(event.kind), event.at, _target(event), event.query, event.device_id, theme=_theme(event)),
        )
        if row.kind is KidEventKind.WATCH:
            row.seconds += event.seconds

    targets = {row.target for rows in by_day.values() for row in rows.values() if row.target}
    items = youtube.items_out(db, targets, now)
    labels = {
        device_id: label
        for device_id, label in db.execute(
            select(KidDevice.device_id, KidDevice.label).where(KidDevice.kid_id == kid.id)
        )
    }
    return HistoryResponse(
        days=[
            HistoryDay(
                day=day,
                watch_minutes=sum(row.seconds for row in rows.values()) // _SECONDS_PER_MINUTE,
                items=[_item(row, items, labels) for row in rows.values()],
            )
            for day, rows in by_day.items()
        ]
    )


def _item(
    row: _Row, items: dict[tuple[TargetKind, str], ItemOut], labels: dict[str, str]
) -> HistoryItem:
    return HistoryItem(
        kind=row.kind,
        at=row.at,
        minutes=_minutes(row.seconds),
        item=items[row.target] if row.target else None,
        query=row.query,
        device_label=labels.get(row.device_id) if row.device_id else None,
        theme=row.theme,
    )


def clear(db: Session, kid_id: str) -> None:
    """„Șterge istoricul”: evenimentele, alertele, minutele din aplicații și tot ce s-a făcut din ele, plus notificările.

    Deciziile agentului rămân, ca orice aprobare, dar fără motive: ele spun ce a văzut copilul. La fel și aplicațiile.
    """
    db.execute(select(Member.id).where(Member.id == kid_id).with_for_update())   # ca la delete_zone: vezi access.still_open
    forget_pushes(db, kid_id)
    counts = [
        db.execute(delete(table).where(table.kid_id == kid_id)).rowcount or 0
        for table in (KidEvent, KidAlert, KidProfile)
    ]
    db.execute(delete(KidProfileCompare).where(KidProfileCompare.kid_id == kid_id))
    db.execute(update(KidAgentAction).where(KidAgentAction.kid_id == kid_id).values(reason=None))
    db.execute(update(KidApp).where(KidApp.kid_id == kid_id).values(reason=None))
    usage.clear(db, kid_id)
    log.info("kids.history_cleared kid_id=%s events=%d alerts=%d profiles=%d", kid_id, *counts)
