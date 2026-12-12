"""Regula de disponibilitate (Țintă, „Cerere de ajutor”: disponibilitate pe fus orar și program).

Pură și deterministă: primește setarea unui om și ora de acum, fără bază de date și fără model.
- `is_available(av, now)`: nu e în orele lui de liniște;
- `local_time(av, now)`: ora la el, „HH:MM”;
- `quiet_ends_at(av, now)`: când se termină orele de liniște în care e acum (UTC), altfel None.

Orele de liniște sunt un interval [de la, până la) în ora locală a fusului ales; dacă „de la” e
după „până la”, intervalul trece peste miezul nopții (22:00–08:00). Nimeni nu e exclus din cauza
lor: cererile de ajutor îi pun doar la urmă, iar „Ajutor acum” ignoră programul (principiul 4).
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from app.contracts import SignalType

FALLBACK_TIME_ZONE = "Europe/Bucharest"
TIME_ZONE_MAX_LENGTH = 64
CLOCK_FORMAT = "%H:%M"
_ZONE_KEY = re.compile(r"[A-Za-z0-9_+\-]+(?:/[A-Za-z0-9_+\-]+)*")
_CLOCK = re.compile(r"([01]\d|2[0-3]):([0-5]\d)")

# Semnalele care nu sunt urgente: notificarea lor așteaptă sfârșitul orelor de liniște (livrarea
# apare totuși imediat în inbox). HELP_REQUEST și HELP_NOW nu se amână niciodată.
DEFERRABLE_PUSH_SIGNALS: frozenset[str] = frozenset({SignalType.SHIELD_STATUS.value, SignalType.PROPOSAL.value})

UNKNOWN_ZONE = "Nu cunosc acest fus orar. Alege unul din listă, de exemplu Europe/Bucharest."
BAD_CLOCK = "Ora se scrie ca HH:MM, de exemplu 22:00."
ONE_CLOCK = "Pentru orele de liniște alege ambele ore: de la și până la."
SAME_CLOCK = "Orele de liniște încep și se termină la aceeași oră. Alege două ore diferite."


class AvailabilityError(ValueError):
    """O setare greșită; mesajul e pentru om (în română)."""


@dataclass(frozen=True)
class Availability:
    time_zone: str
    quiet_from: time | None = None
    quiet_to: time | None = None

    @property
    def has_quiet_hours(self) -> bool:
        return self.quiet_from is not None and self.quiet_to is not None


# ------------------------------------------------------------------ validarea


def zone_of(time_zone: str) -> ZoneInfo:
    """Fusul IANA; AvailabilityError dacă numele nu e valid sau nu există."""
    if not (0 < len(time_zone) <= TIME_ZONE_MAX_LENGTH) or not _ZONE_KEY.fullmatch(time_zone):
        raise AvailabilityError(UNKNOWN_ZONE)
    try:
        return ZoneInfo(time_zone)
    except (ZoneInfoNotFoundError, ValueError, OSError):
        raise AvailabilityError(UNKNOWN_ZONE) from None


def parse_clock(value: str) -> time:
    match = _CLOCK.fullmatch(value)
    if match is None:
        raise AvailabilityError(BAD_CLOCK)
    return time(int(match.group(1)), int(match.group(2)))


def parse_setting(time_zone: str, quiet_from: str | None, quiet_to: str | None) -> Availability:
    """Setarea trimisă de om: fus valid; orele de liniște ambele sau niciuna, diferite între ele."""
    zone_of(time_zone)
    if (quiet_from is None) != (quiet_to is None):
        raise AvailabilityError(ONE_CLOCK)
    if quiet_from is None or quiet_to is None:
        return Availability(time_zone=time_zone)
    start, end = parse_clock(quiet_from), parse_clock(quiet_to)
    if start == end:
        raise AvailabilityError(SAME_CLOCK)
    return Availability(time_zone=time_zone, quiet_from=start, quiet_to=end)


def from_row(time_zone: str | None, quiet_from: str | None, quiet_to: str | None) -> Availability:
    """Din bază, fără să arunce: un fus stricat devine cel de rezervă, o oră stricată, fără liniște."""
    try:
        zone_of(time_zone or "")
        zone = time_zone or FALLBACK_TIME_ZONE
    except AvailabilityError:
        zone = FALLBACK_TIME_ZONE
    try:
        return parse_setting(zone, quiet_from, quiet_to)
    except AvailabilityError:
        return Availability(time_zone=zone)


def clock_text(value: time | None) -> str | None:
    return value.strftime(CLOCK_FORMAT) if value is not None else None


# ------------------------------------------------------------------ regula


def _local(av: Availability, now: datetime) -> datetime:
    try:
        zone = zone_of(av.time_zone)
    except AvailabilityError:
        zone = ZoneInfo(FALLBACK_TIME_ZONE)
    return _aware(now).astimezone(zone)


def _aware(now: datetime) -> datetime:
    return now if now.tzinfo is not None else now.replace(tzinfo=timezone.utc)


def local_time(av: Availability, now: datetime) -> str:
    """Ora la el, „HH:MM”."""
    return _local(av, now).strftime(CLOCK_FORMAT)


def is_quiet(av: Availability, now: datetime) -> bool:
    if av.quiet_from is None or av.quiet_to is None:
        return False
    clock = _local(av, now).time().replace(tzinfo=None)
    if av.quiet_from < av.quiet_to:
        return av.quiet_from <= clock < av.quiet_to
    return clock >= av.quiet_from or clock < av.quiet_to


def is_available(av: Availability, now: datetime) -> bool:
    """Poate fi anunțat acum: nu e în orele lui de liniște."""
    return not is_quiet(av, now)


def quiet_ends_at(av: Availability, now: datetime) -> datetime | None:
    """Sfârșitul orelor de liniște în care e acum (UTC); None dacă nu e în ore de liniște."""
    if not is_quiet(av, now) or av.quiet_to is None:
        return None
    local_now = _local(av, now)
    end = _at(local_now.date(), av.quiet_to, local_now.tzinfo)
    if end <= local_now:
        end = _at(local_now.date() + timedelta(days=1), av.quiet_to, local_now.tzinfo)
    return end.astimezone(timezone.utc)


def _at(day: date, clock: time, zone: object) -> datetime:
    return datetime.combine(day, clock, tzinfo=zone)  # type: ignore[arg-type]


def order_available_first(ids: tuple[str, ...], settings: dict[str, Availability], now: datetime) -> tuple[str, ...]:
    """Întâi cei disponibili acum, apoi cei în ore de liniște; fiecare grup în ordinea primită
    (prioritatea). Nimeni nu e scos din listă."""
    available = tuple(i for i in ids if i not in settings or is_available(settings[i], now))
    quiet = tuple(i for i in ids if i not in available)
    return available + quiet
