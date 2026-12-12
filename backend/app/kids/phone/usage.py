"""Minutele din aplicații: ce trimite telefonul, ce vede tutorele și ce ajunge în profil.

Telefonul retrimite ultimele zile întregi, deci un rând se înlocuiește, nu se adună. Din același motiv, la „Șterge
istoricul” ținem minte cât era deja socotit: altfel minutele șterse s-ar întoarce la următoarea trimitere. Rândurile
acelea au doar o amprentă în locul pachetului, ca în `help_targets.py`. Funcțiile nu fac commit.
"""

from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import delete, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.auth import hash_token
from app.contracts_phone import MAX_USAGE_DAYS, AppCategory, AppUsageDay
from app.db import utcnow
from app.db_phone import KidApp, KidAppUsage
from app.kids.agent import settings as agent_settings
from app.kids.phone import apps, catalog

WEEK_DAYS = 7
MAX_AGE = timedelta(days=MAX_USAGE_DAYS)
TOP_APPS = 3
_ERASED = "-"                     # un pachet începe mereu cu o literă
_GAMES = (AppCategory.GAME.value,)
_SOCIAL = (AppCategory.SOCIAL.value,)


@dataclass(frozen=True)
class Minutes:
    today: int = 0
    week: int = 0
    late_week: int = 0


@dataclass(frozen=True)
class PhoneWeek:
    """Minute: (ultimele 7 zile, cele 7 de dinainte). `days`: zilele în care a folosit telefonul, din amândouă."""

    total: tuple[int, int] = (0, 0)
    games: tuple[int, int] = (0, 0)
    social: tuple[int, int] = (0, 0)
    late: tuple[int, int] = (0, 0)
    top: tuple[tuple[str, int], ...] = ()      # numele și minutele, cele mai folosite întâi
    days: frozenset[date] = frozenset()


def save(db: Session, kid_id: str, device_id: str, days: list[AppUsageDay], today: date) -> int:
    """Zilele din viitor și cele mai vechi de 3 zile se sar, la fel aplicațiile necunoscute sau de ajutor."""
    known = set(
        db.scalars(select(KidApp.package).where(KidApp.kid_id == kid_id, KidApp.state != apps.PRIVATE))
    )
    usable = {day.day: day.apps for day in days if timedelta(0) <= today - day.day <= MAX_AGE}
    erased = _erased(db, device_id, set(usable))
    rows: dict[tuple[date, str], dict[str, object]] = {}
    for day, used in usable.items():
        for item in used:
            if item.package not in known:
                continue
            gone, gone_late = erased.get((day, _mark(kid_id, item.package)), (0, 0)) if erased else (0, 0)
            seconds = max(0, item.seconds - gone)
            if gone and not seconds:
                continue
            rows[day, item.package] = {
                "kid_id": kid_id, "device_id": device_id, "day": day, "package": item.package, "seconds": seconds,
                "late_seconds": min(seconds, max(0, item.late_seconds - gone_late)),
            }
    if rows:
        statement = insert(KidAppUsage).values(list(rows.values()))
        new = statement.excluded
        db.execute(
            statement.on_conflict_do_update(
                index_elements=[KidAppUsage.kid_id, KidAppUsage.device_id, KidAppUsage.day, KidAppUsage.package],
                set_={"seconds": new.seconds, "late_seconds": new.late_seconds},
            )
        )
    return len(rows)


def _mark(kid_id: str, package: str) -> str:
    return _ERASED + hash_token(f"erased-usage:{kid_id}:{package}")


def _erased(db: Session, device_id: str, days: set[date]) -> dict[tuple[date, str], tuple[int, int]]:
    rows = db.execute(
        select(KidAppUsage.day, KidAppUsage.package, KidAppUsage.seconds, KidAppUsage.late_seconds).where(
            KidAppUsage.device_id == device_id,
            KidAppUsage.day.in_(days),
            KidAppUsage.package.startswith(_ERASED),
        )
    )
    return {(day, mark): (seconds, late) for day, mark, seconds, late in rows}


def clear(db: Session, kid_id: str) -> None:
    """„Șterge istoricul”: nu mai rămâne ce aplicații a folosit. Zilele pe care telefonul le retrimite încep de la zero."""
    gone = db.execute(
        delete(KidAppUsage)
        .where(KidAppUsage.kid_id == kid_id)
        .returning(
            KidAppUsage.device_id, KidAppUsage.day, KidAppUsage.package, KidAppUsage.seconds, KidAppUsage.late_seconds
        )
    ).all()
    oldest = utcnow().date() - MAX_AGE - timedelta(days=1)      # o zi în plus: ziua telefonului nu e cea UTC
    counted: Counter[tuple[str, date, str]] = Counter()
    late: Counter[tuple[str, date, str]] = Counter()
    for device_id, day, package, seconds, late_seconds in gone:
        if day < oldest:
            continue
        key = device_id, day, package if package.startswith(_ERASED) else _mark(kid_id, package)
        counted[key] += seconds
        late[key] += late_seconds
    if counted:
        db.execute(
            insert(KidAppUsage).values([
                {
                    "kid_id": kid_id, "device_id": key[0], "day": key[1], "package": key[2], "seconds": seconds,
                    "late_seconds": late[key],
                }
                for key, seconds in counted.items()
            ])
        )


# ------------------------------------------------------------- citirea


def _rows(db: Session, kid_id: str, since: date, until: date) -> list[tuple[str, date, int, int]]:
    """(pachetul, ziua, secunde, secunde târziu), de pe toate telefoanele copilului."""
    found = db.execute(
        select(KidAppUsage.package, KidAppUsage.day, KidAppUsage.seconds, KidAppUsage.late_seconds).where(
            KidAppUsage.kid_id == kid_id,
            KidAppUsage.day >= since,
            KidAppUsage.day <= until,
            KidAppUsage.seconds > 0,
            ~KidAppUsage.package.startswith(_ERASED),
        )
    )
    return [tuple(row) for row in found]


def minutes(db: Session, kid_id: str, today: date) -> dict[str, Minutes]:
    """Pe aplicație: azi, în ultimele 7 zile cu tot cu azi și, din ele, după ora 22:00."""
    now: Counter[str] = Counter()
    week: Counter[str] = Counter()
    late: Counter[str] = Counter()
    for package, day, seconds, late_seconds in _rows(db, kid_id, today - timedelta(days=WEEK_DAYS - 1), today):
        week[package] += seconds
        late[package] += late_seconds
        now[package] += seconds if day == today else 0
    return {package: Minutes(now[package] // 60, week[package] // 60, late[package] // 60) for package in week}


def phone_week(db: Session, kid_id: str, zone: ZoneInfo, now: datetime) -> PhoneWeek:
    """Pentru profil: doar aplicațiile pe care le vede și tutorele, fără cele ale telefonului (ecranul de pornire etc.)."""
    today = now.astimezone(zone).date()
    this_week = today - timedelta(days=WEEK_DAYS - 1)
    checking = agent_settings.working(db, kid_id) is not None
    titles = {
        row.package: row.title
        for row in apps.visible(db, kid_id, now, checking)
        if not apps.is_protected(row.package)
    }
    rows = [row for row in _rows(db, kid_id, this_week - timedelta(days=WEEK_DAYS), today) if row[0] in titles]
    if not rows:
        return PhoneWeek()
    known = catalog.rows(db, {row[0] for row in rows})
    kinds = {package: item.category for package, item in known.items()}
    per_app: Counter[str] = Counter()
    for package, day, seconds, _ in rows:
        per_app[package] += seconds if day >= this_week else 0

    def pair(column: int, only: tuple[str, ...] | None = None) -> tuple[int, int]:
        picked = [row for row in rows if only is None or kinds.get(row[0]) in only]
        before = sum(row[column] for row in picked if row[1] < this_week)
        return round((sum(row[column] for row in picked) - before) / 60), round(before / 60)

    top = [(package, seconds // 60) for package, seconds in per_app.most_common(TOP_APPS) if seconds >= 60]
    return PhoneWeek(
        total=pair(2),
        games=pair(2, _GAMES),
        social=pair(2, _SOCIAL),
        late=pair(3),
        top=tuple(((known[p].title if p in known else None) or titles[p], spent) for p, spent in top),
        days=frozenset(row[1] for row in rows),
    )
