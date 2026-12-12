"""Cifrele din profil, calculate în cod din `kid_events` și din minutele telefonului: ultimele 7 zile față de cele 7
de dinainte.

Fiecare cifră devine un `ProfileFact` cu id și text în română; observațiile din profil pot trimite doar
la aceste id-uri. Alertele, mesajele și aplicațiile de ajutor nu intră aici în niciun fel: nici categoria, nici numărul lor.
Temele grele (`theme:VIOLENCE` …) numără doar căutările verificate de model, cele care au și text în istoric; cele ale
video-urilor (`theme:video:VIOLENCE`, minute) vin din titluri, doar cu KIDS_TITLE_ANALYSIS (`title_themes.py`).
"""

from __future__ import annotations

from collections import Counter
from dataclasses import dataclass, field, replace
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import case, distinct, func, or_, select
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts_kids import KidEventKind, KidTopic, ProfileFact, SearchTheme
from app.db_kids import KidEvent, KidRequest, KidSettings, YoutubeItem
from app.kids.access import day_start
from app.kids.phone import usage
from app.kids.phone.usage import PhoneWeek

WEEK = timedelta(days=7)
LATE_FROM_HOUR = 22          # „târziu”: de la 22:00 …
LATE_UNTIL_HOUR = 5          # … până la 5 dimineața, în fusul familiei
MAX_QUERIES = 40             # câte căutări ajung, ca date, la model
MAX_TITLES = 40
MIN_WATCH_MINUTES = 20       # sub atât și sub MIN_EVENTS nu se face profil
MIN_EVENTS = 5
LIMIT_TOLERANCE = 5          # minute peste limită care nu se pun la socoteală

TOPIC_PREFIX = "topic:"
THEME_PREFIX = "theme:"
VIDEO_THEME_PREFIX = "theme:video:"   # tot „theme:”: agentul și ideile de discuție le tratează la fel
FACT_WATCH = "watch"
FACT_LATE = "late"
FACT_SEARCHES = "searches"
FACT_SITES = "sites"
FACT_BLOCKED = "blocked"
FACT_DAYS = "days"
FACT_CHANNELS = "channels"
FACT_LIMIT = "limit"         # doar când există o limită de minute
FACT_SPREAD = "spread"
FACT_ASKS = "asks"
FACT_PHONE_TOP = "phone_top"         # cele de pe telefon: doar când Vatra rulează pe telefonul copilului
FACT_PHONE_GAMES = "phone_games"
FACT_PHONE_SOCIAL = "phone_social"
FACT_PHONE_LATE = "phone_late"
APP_NAME_MAX = 35            # trei nume, cu minutele lor, încap în textul unei cifre
HABIT_DAYS = 14              # zile calendaristice, cu tot cu azi
MIN_TRAIT_DAYS = 7           # zile cu activitate din ultimele 14; sub atât nicio trăsătură nu primește un nivel

TOPIC_LABELS: dict[KidTopic, str] = {
    KidTopic.LEARNING: "Învățare",
    KidTopic.SCIENCE: "Știință",
    KidTopic.STORIES: "Povești",
    KidTopic.CARTOONS: "Desene animate",
    KidTopic.MUSIC: "Muzică",
    KidTopic.CRAFTS: "Desen și lucru manual",
    KidTopic.GAMES: "Jocuri",
    KidTopic.SPORT: "Sport",
    KidTopic.NATURE: "Natură și animale",
    KidTopic.OTHER: "Altceva",
}

# „Căutări despre …”
THEME_LABELS: dict[SearchTheme, str] = {
    SearchTheme.VIOLENCE: "violență",
    SearchTheme.WEAPONS: "arme",
    SearchTheme.EXTREMISM: "terorism și extremism",
    SearchTheme.DRUGS: "droguri",
    SearchTheme.GAMBLING: "pariuri și jocuri de noroc",
    SearchTheme.ADULT: "sex și conținut pentru adulți",
}


@dataclass(frozen=True)
class Pair:
    """O cifră acum și cu o săptămână înainte."""

    now: int = 0
    before: int = 0

    @property
    def empty(self) -> bool:
        return self.now == 0 and self.before == 0


@dataclass(frozen=True)
class WeekStats:
    watch: Pair                              # minute
    topics: dict[KidTopic, Pair]             # minute pe temă, cele mai multe întâi
    late: Pair                               # minute după 22:00
    searches: Pair               # doar cele cu text: restul sunt ascunse și tutorelui
    sites: Pair                              # site-uri diferite
    blocked: Pair
    events: int                              # câte evenimente sunt în ultimele 7 zile
    themes: dict[SearchTheme, Pair]          # căutări pe teme grele, cele mai multe întâi; fără cele cu zero
    video_themes: dict[SearchTheme, Pair] = field(default_factory=dict)   # minute, din titluri; idem
    phone: PhoneWeek = PhoneWeek()           # minutele din aplicații; gol fără telefon

    @property
    def enough(self) -> bool:
        """Un copil care are doar telefon poate avea și el profil."""
        return max(self.watch.now, self.phone.total[0]) >= MIN_WATCH_MINUTES or self.events >= MIN_EVENTS


def count_ro(n: int, one: str, many: str) -> str:
    """„un minut”, „5 minute”, „35 de minute”, „101 minute”."""
    if n == 1:
        return one
    return f"{n} de {many}" if n and (n % 100 == 0 or n % 100 >= 20) else f"{n} {many}"


def minutes_ro(n: int) -> str:
    return count_ro(n, "un minut", "minute")


def is_late(zone: ZoneInfo):
    """Condiția SQL „după 22:00”, pe ora locală a familiei."""
    hour = func.extract("hour", func.timezone(zone.key, KidEvent.at))
    return or_(hour >= LATE_FROM_HOUR, hour < LATE_UNTIL_HOUR)


def week_stats(db: Session, kid_id: str, zone: ZoneInfo, now: datetime) -> WeekStats:
    this_week = (KidEvent.at > now - WEEK).label("this_week")
    late = is_late(zone).label("late")
    in_window = (KidEvent.kid_id == kid_id, KidEvent.at > now - 2 * WEEK, KidEvent.at <= now)
    with_text = KidEvent.query.is_not(None).label("with_text")
    rows = db.execute(
        select(KidEvent.kind, KidEvent.topic, this_week, late, with_text, func.count(), func.sum(KidEvent.seconds))
        .where(*in_window)
        .group_by(KidEvent.kind, KidEvent.topic, this_week, late, with_text)
    ).all()
    seconds: Counter[tuple[str, bool]] = Counter()
    counts: Counter[tuple[str, bool]] = Counter()
    readable: Counter[bool] = Counter()
    themes: Counter[tuple[str, bool]] = Counter()
    for kind, topic, current, is_late_row, has_text, count, total in rows:
        counts[kind, current] += count
        readable[current] += count if has_text else 0
        if kind == KidEventKind.SEARCH.value and has_text and topic in SearchTheme:
            themes[topic, current] += count
        if kind != KidEventKind.WATCH.value:
            continue
        seconds[FACT_WATCH, current] += total or 0
        if is_late_row:
            seconds[FACT_LATE, current] += total or 0
        if topic in KidTopic:
            seconds[topic, current] += total or 0

    def minutes(key: str) -> Pair:
        return Pair(round(seconds[key, True] / 60), round(seconds[key, False] / 60))

    def counted(kind: KidEventKind) -> Pair:
        return Pair(counts[kind.value, True], counts[kind.value, False])

    sites = db.execute(
        select(
            func.count(distinct(case((this_week, KidEvent.domain)))),
            func.count(distinct(case((~(KidEvent.at > now - WEEK), KidEvent.domain)))),
        ).where(*in_window, KidEvent.kind == KidEventKind.SITE.value)
    ).one()
    topics = {topic: minutes(topic.value) for topic in KidTopic}
    ordered = sorted(topics.items(), key=lambda pair: (-pair[1].now, -pair[1].before))
    heavy = {theme: Pair(themes[theme.value, True], themes[theme.value, False]) for theme in SearchTheme}
    heavy_ordered = sorted(heavy.items(), key=lambda pair: (-pair[1].now, -pair[1].before))
    return WeekStats(
        watch=minutes(FACT_WATCH),
        topics={topic: pair for topic, pair in ordered if not pair.empty},
        late=minutes(FACT_LATE),
        searches=Pair(readable[True], readable[False]),
        sites=Pair(*sites),
        blocked=counted(KidEventKind.BLOCKED),
        events=sum(count for (_, current), count in counts.items() if current),
        phone=usage.phone_week(db, kid_id, zone, now),
        themes={theme: pair for theme, pair in heavy_ordered if not pair.empty},
    )


def facts_out(stats: WeekStats) -> list[ProfileFact]:
    """Cifrele, ca text. Minutele de YouTube apar mereu; restul, doar dacă nu sunt zero în ambele săptămâni."""
    facts = [
        ProfileFact(
            id=FACT_WATCH,
            text=f"YouTube, în ultimele 7 zile: {minutes_ro(stats.watch.now)}, față de "
            f"{minutes_ro(stats.watch.before)} în cele 7 zile de dinainte",
        )
    ]
    facts += [
        ProfileFact(id=f"{TOPIC_PREFIX}{topic.value}", text=_minutes_line(TOPIC_LABELS[topic], pair))
        for topic, pair in stats.topics.items()
    ]
    if not stats.late.empty:
        facts.append(ProfileFact(id=FACT_LATE, text=_minutes_line(f"După ora {LATE_FROM_HOUR}:00", stats.late)))
    for fact_id, label, pair in (
        (FACT_SEARCHES, "Căutări", stats.searches),
        (FACT_SITES, "Site-uri diferite deschise", stats.sites),
        (FACT_BLOCKED, "Încercări blocate", stats.blocked),
    ):
        if not pair.empty:
            facts.append(ProfileFact(id=fact_id, text=f"{label}: {pair.now}, față de {pair.before}"))
    facts += [
        ProfileFact(id=theme_id(theme), text=f"Căutări despre {THEME_LABELS[theme]}: {pair.now}, față de {pair.before}")
        for theme, pair in stats.themes.items()
    ]
    facts += [
        ProfileFact(id=video_theme_id(theme), text=_minutes_line(f"Video-uri despre {THEME_LABELS[theme]}", pair))
        for theme, pair in stats.video_themes.items()
    ]
    return facts + _phone_facts(stats.phone)


def _phone_facts(phone: PhoneWeek) -> list[ProfileFact]:
    facts = [
        ProfileFact(id=fact_id, text=_minutes_line(label, Pair(*minutes)))
        for fact_id, label, minutes in (
            (FACT_PHONE_GAMES, "Jocuri pe telefon", phone.games),
            (FACT_PHONE_SOCIAL, "Rețele sociale pe telefon", phone.social),
            (FACT_PHONE_LATE, f"Telefon după ora {LATE_FROM_HOUR}:00", phone.late),
        )
        if any(minutes)
    ]
    if phone.top:
        names = ", ".join(f"{title[:APP_NAME_MAX]} ({minutes_ro(minutes)})" for title, minutes in phone.top)
        facts.append(ProfileFact(id=FACT_PHONE_TOP, text=f"Cele mai folosite aplicații: {names}"))
    return facts


def theme_id(theme: SearchTheme) -> str:
    return f"{THEME_PREFIX}{theme.value}"


def video_theme_id(theme: SearchTheme) -> str:
    return f"{VIDEO_THEME_PREFIX}{theme.value}"


@dataclass(frozen=True)
class Watched:
    title: str
    this_week: bool
    seconds: int


def watched_titles(db: Session, kid_id: str, now: datetime) -> list[Watched]:
    """Titlurile video-urilor văzute în ultimele 14 zile, cu secundele; goală cât KIDS_TITLE_ANALYSIS=false."""
    if not kids_settings.title_analysis:
        return []
    this_week = (KidEvent.at > now - WEEK).label("this_week")
    rows = db.execute(
        select(YoutubeItem.title, this_week, func.sum(KidEvent.seconds))
        .join(KidEvent, KidEvent.video_id == YoutubeItem.youtube_id)
        .where(
            YoutubeItem.kind == "VIDEO",
            KidEvent.kid_id == kid_id,
            KidEvent.kind == KidEventKind.WATCH.value,
            KidEvent.at > now - 2 * WEEK,
            KidEvent.at <= now,
        )
        .group_by(YoutubeItem.title, this_week)
    ).all()
    return [Watched(title, bool(current), int(total or 0)) for title, current, total in rows]


def with_video_themes(stats: WeekStats, watched: list[Watched], themes: dict[str, SearchTheme]) -> WeekStats:
    """Minutele pe temă grea, din titlurile care au una."""
    seconds: Counter[tuple[SearchTheme, bool]] = Counter()
    for item in watched:
        if (theme := themes.get(item.title)) is not None:
            seconds[theme, item.this_week] += item.seconds
    pairs = {theme: Pair(round(seconds[theme, True] / 60), round(seconds[theme, False] / 60)) for theme in SearchTheme}
    ordered = sorted(pairs.items(), key=lambda pair: (-pair[1].now, -pair[1].before))
    return replace(stats, video_themes={theme: pair for theme, pair in ordered if not pair.empty})


def habit_facts(
    db: Session, settings: KidSettings, zone: ZoneInfo, now: datetime, phone_days: frozenset[date] = frozenset()
) -> tuple[list[ProfileFact], int]:
    """Obiceiurile din ultimele două săptămâni, din care se pot citi trăsăturile, și în câte zile a fost activ."""
    kid_id, since = settings.kid_id, day_start(now - timedelta(days=HABIT_DAYS - 1), zone)
    window = (KidEvent.kid_id == kid_id, KidEvent.at > since, KidEvent.at <= now)
    day = func.date(func.timezone(zone.key, KidEvent.at))
    active = len(set(db.scalars(select(day).where(*window).distinct())) | phone_days)
    channels, opened = db.execute(
        select(func.count(distinct(KidEvent.channel_id)), func.count(distinct(KidEvent.video_id))).where(*window)
    ).one()
    facts = [ProfileFact(id=FACT_DAYS, text=f"Zile cu activitate, din ultimele {HABIT_DAYS}: {active}")]
    if channels:
        seen = f"{count_ro(channels, 'un canal', 'canale')} și {count_ro(opened, 'un video', 'video-uri')}"
        facts.append(ProfileFact(id=FACT_CHANNELS, text=f"În ultimele {HABIT_DAYS} zile: {seen}"))
    days = daily_minutes(db, kid_id, zone, since, now)
    if days:
        low, high = min(days.values()), max(days.values())
        spread = minutes_ro(high) if low == high else f"între {low} și {minutes_ro(high)}"
        facts.append(ProfileFact(id=FACT_SPREAD, text=f"YouTube, în zilele în care s-a uitat: {spread}"))
        if settings.daily_minutes is not None:
            over = sum(1 for minutes in days.values() if minutes > settings.daily_minutes + LIMIT_TOLERANCE)
            text = f"Limita e de {minutes_ro(settings.daily_minutes)} pe zi; a trecut de ea în {over} din {count_ro(len(days), 'o zi', 'zile')}"
            facts.append(ProfileFact(id=FACT_LIMIT, text=text))
    asked = db.scalar(
        select(func.count()).select_from(KidRequest).where(KidRequest.kid_id == kid_id, KidRequest.created_at > since)
    )
    if asked:
        times = count_ro(asked, "o dată", "ori")
        text = f"A cerut voie pentru video-uri, canale, site-uri sau aplicații, în ultimele {HABIT_DAYS} zile: {times}"
        facts.append(ProfileFact(id=FACT_ASKS, text=text))
    return facts, active


def _minutes_line(label: str, pair: Pair) -> str:
    return f"{label}: {minutes_ro(pair.now)}, față de {pair.before}"


def recent_queries(db: Session, kid_id: str, now: datetime) -> list[str]:
    """Căutările diferite din ultimele 7 zile, cele mai noi întâi. Intră la model doar ca DATE."""
    last = func.max(KidEvent.at)
    return list(
        db.scalars(
            select(KidEvent.query)
            .where(
                KidEvent.kid_id == kid_id,
                KidEvent.kind == KidEventKind.SEARCH.value,
                KidEvent.query.is_not(None),
                KidEvent.at > now - WEEK,
                KidEvent.at <= now,
            )
            .group_by(KidEvent.query)
            .order_by(last.desc())
            .limit(MAX_QUERIES)
        )
    )


def recent_titles(db: Session, kid_id: str, now: datetime) -> list[str]:
    """Titlurile video-urilor văzute; lista e goală cât KIDS_TITLE_ANALYSIS=false (WP-K0, regula 5)."""
    if not kids_settings.title_analysis:
        return []
    return list(
        db.scalars(
            select(YoutubeItem.title)
            .join(KidEvent, KidEvent.video_id == YoutubeItem.youtube_id)
            .where(
                YoutubeItem.kind == "VIDEO",
                KidEvent.kid_id == kid_id,
                KidEvent.kind == KidEventKind.WATCH.value,
                KidEvent.at > now - WEEK,
                KidEvent.at <= now,
            )
            .group_by(YoutubeItem.title)
            .order_by(func.sum(KidEvent.seconds).desc())
            .limit(MAX_TITLES)
        )
    )


def daily_minutes(
    db: Session, kid_id: str, zone: ZoneInfo, since: datetime, now: datetime
) -> dict[date, int]:
    """Minutele de YouTube pe zi, în fusul familiei; doar zilele în care s-a uitat la ceva."""
    day = func.date(func.timezone(zone.key, KidEvent.at)).label("day")
    rows = db.execute(
        select(day, func.sum(KidEvent.seconds))
        .where(
            KidEvent.kid_id == kid_id,
            KidEvent.kind == KidEventKind.WATCH.value,
            KidEvent.at > since,
            KidEvent.at <= now,
        )
        .group_by(day)
    ).all()
    return {row_day: round((total or 0) / 60) for row_day, total in rows}


def late_minutes(db: Session, kid_id: str, zone: ZoneInfo, since: datetime, now: datetime) -> int:
    total = db.scalar(
        select(func.sum(KidEvent.seconds)).where(
            KidEvent.kid_id == kid_id,
            KidEvent.kind == KidEventKind.WATCH.value,
            KidEvent.at > since,
            KidEvent.at <= now,
            is_late(zone),
        )
    )
    return round((total or 0) / 60)
