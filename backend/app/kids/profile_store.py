"""Profilul făcut de AI: când se face, unde se salvează și cum ajunge la tutore și la copil.

Un rând pe copil și săptămână (`week_start` = luni, în fusul familiei). Se reface cel mult o dată pe zi, dacă au apărut
date noi; refacerea îl înlocuiește, dar păstrează răspunsul copilului. Nu citește profilul scris de părinte. `generate`
face un commit înainte de apelul modelului, ca să nu țină o conexiune la bază cât așteaptă; salvarea o încheie cel care
a chemat.
"""

from __future__ import annotations

import logging
from datetime import date, datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.config_kids import kids_settings
from app.contracts_kids import (
    NOTICE_VERSION,
    KidProfileContent,
    KidProfileOut,
    KidTopic,
    MyProfileResponse,
    ProfileSource,
)
from app.db import Member, new_id
from app.db_kids import KidEvent, KidProfile, KidSettings
from app.family import errors
from app.kids import danger, events, theme_notify, tier_advice
from app.kids.access import KidAccess, family_zone, still_open
from app.kids.phone.usage import phone_week
from app.kids.profile_agent import build_content
from app.kids.profile_facts import (
    TOPIC_PREFIX,
    facts_out,
    habit_facts,
    recent_queries,
    recent_titles,
    watched_titles,
    week_stats,
    with_video_themes,
)
from app.kids.recommendations import suggest
from app.kids.title_themes import title_themes

log = logging.getLogger(__name__)

REBUILD_AFTER = timedelta(minutes=10)
_tries = SlidingWindowLimiter(limit=1, window_s=REBUILD_AFTER.total_seconds())
PROFILE_TIER = 3             # de la treapta asta copilul vede profilul și poate răspunde

_NONE_YET = "Încă nu există un profil. Apare după prima săptămână de folosire."
_NOTICE_FIRST = "Copilul trebuie să vadă întâi informarea, pe dispozitivul lui."
_NOT_ENOUGH = (
    "Încă nu sunt destule date pentru un profil: e nevoie de cel puțin 20 de minute de YouTube sau de aplicații "
    "pe telefon, ori de 5 activități în ultimele 7 zile."
)
_CLOSED = "Zona copilului s-a schimbat între timp. Încearcă din nou."
_TOO_SOON = "Profilul tocmai a fost făcut. Îl poți reface peste câteva minute."
_NO_MODEL = "Profilul nu s-a putut reface acum, așa că îl vezi pe cel dinainte. Încearcă mai târziu."
_ONLY_TIER_3 = "Răspunsul la profil e disponibil de la treapta 3."


def week_start(db: Session, kid: Member, now: datetime) -> date:
    local = now.astimezone(family_zone(db, kid)).date()
    return local - timedelta(days=local.weekday())


def latest(db: Session, kid_id: str) -> KidProfile | None:
    return db.scalar(
        select(KidProfile).where(KidProfile.kid_id == kid_id).order_by(KidProfile.week_start.desc()).limit(1)
    )


def current_profile(db: Session, settings: KidSettings) -> KidProfileOut:
    row = latest(db, settings.kid_id)
    if row is None:
        raise errors.not_found(_NONE_YET)
    return profile_out(db, row, settings)


def request_profile(db: Session, kid: Member, settings: KidSettings, now: datetime) -> KidProfile:
    """La cererea tutorelui: cel mult o dată la 10 minute (429)."""
    row = latest(db, kid.id)
    if (row is not None and now - row.created_at < REBUILD_AFTER) or _tries.blocked(kid.id):
        raise errors.too_many(_TOO_SOON)
    _tries.hit(kid.id)
    before = row.created_at if row is not None else None
    made = generate(db, kid, settings, now)
    if made.created_at == before:
        db.commit()      # propunerea de treaptă, dacă a apărut una, rămâne
        raise errors.conflict(_NO_MODEL)
    return made


def generate(db: Session, kid: Member, settings: KidSettings, now: datetime, notify: bool = False) -> KidProfile:
    """Cifrele, textul (AI sau reguli), salvarea și, dacă e cazul, o propunere de treaptă. 409 fără date.

    Când modelul nu merge, textul din reguli nu ia locul profilului AI din aceeași săptămână: acela rămâne neatins.
    [notify]: doar profilul făcut de worker anunță tutorii care au cerut-o (`theme_notify`).
    """
    if (settings.notice_version or 0) < NOTICE_VERSION:
        raise errors.conflict(_NOTICE_FIRST)
    zone = family_zone(db, kid)
    stats = week_stats(db, kid.id, zone, now)
    if not stats.enough:
        raise errors.conflict(_NOT_ENOUGH)
    habits, active_days = habit_facts(db, settings, zone, now, stats.phone.days)
    queries = recent_queries(db, kid.id, now)
    titles = recent_titles(db, kid.id, now)
    watched = watched_titles(db, kid.id, now)
    monday = week_start(db, kid, now)
    last_event = db.scalar(select(func.max(KidEvent.seq)).where(KidEvent.kid_id == kid.id))
    db.commit()   # eliberează conexiunea cât lucrează modelul
    if watched:
        stats = with_video_themes(stats, watched, title_themes([item.title for item in watched]))
    facts = facts_out(stats) + habits
    content, source = build_content(stats, facts, queries, titles, active_days)
    if not still_open(db, KidAccess(kid=kid, settings=settings, caller=kid)):
        raise errors.conflict(_CLOSED)
    events_gone = last_event is not None and db.scalar(select(KidEvent.seq).where(KidEvent.seq == last_event)) is None
    phone_gone = bool(stats.phone.days) and not phone_week(db, kid.id, zone, now).days
    if events_gone or phone_gone:
        raise errors.conflict(_CLOSED)   # „Șterge istoricul” între timp: profilul nu readuce ce s-a șters
    values = {"source": source.value, "content": content.model_dump(mode="json"), "created_at": now}
    better = KidProfile.source != ProfileSource.AI.value if source is not ProfileSource.AI else None
    db.execute(
        insert(KidProfile)
        .values(id=new_id("prf"), kid_id=kid.id, week_start=monday, **values)
        .on_conflict_do_update(constraint="uq_kid_profiles_week", set_=values, where=better)
    )
    row = db.scalar(
        select(KidProfile)
        .where(KidProfile.kid_id == kid.id, KidProfile.week_start == monday)
        .execution_options(populate_existing=True)
    )
    if row is None:
        raise errors.not_found(_NONE_YET)
    tier_advice.consider(db, settings, zone, now)
    if notify:
        theme_notify.notify_if_rising(db, kid.id, stats, now)
    log.info("kids.profile_saved kid_id=%s profile_id=%s source=%s facts=%d", kid.id, row.id, source, len(facts))
    return row


def profile_out(db: Session, row: KidProfile, settings: KidSettings) -> KidProfileOut:
    content = KidProfileContent.model_validate(row.content)
    topics = [
        KidTopic(fact.id.removeprefix(TOPIC_PREFIX)) for fact in content.facts if fact.id.startswith(TOPIC_PREFIX)
    ]
    return KidProfileOut(
        week_start=row.week_start,
        created_at=row.created_at,
        source=ProfileSource(row.source),
        content=content,
        suggestions=suggest(db, settings.kid_id, settings.tier, topics),
        kid_reply=row.reply,
    )


# ------------------------------------------------------------- copilul


def my_profile(db: Session, settings: KidSettings) -> MyProfileResponse:
    """Treptele 1–2: doar explicația. Treapta 3: și profilul, același pe care îl vede părintele."""
    row = latest(db, settings.kid_id) if settings.tier >= PROFILE_TIER else None
    return MyProfileResponse(
        tier=settings.tier,
        explanation=explanation(settings.tier),
        profile=profile_out(db, row, settings) if row else None,
    )


_REPLY_UNCHECKED = (
    "Răspunsul nu a putut fi verificat acum, așa că nu l-am trimis. Încearcă mai târziu. "
    "Dacă treci prin ceva greu, poți suna la 116 111. Dacă e urgent, la 112."
)
_REPLY_HELP = (
    "Nu am trimis răspunsul, fiindcă îl citește un părinte. Dacă treci prin ceva greu sau cineva îți face rău, "
    "și de acasă, poți suna la 116 111. Dacă e urgent, la 112. Dacă nu e vorba de asta, scrie-l cu alte cuvinte."
)


def save_reply(db: Session, settings: KidSettings, text: str, now: datetime) -> None:
    """Răspunsul se pune pe ultimul profil; un răspuns nou îl înlocuiește pe cel vechi.

    Îl citește tutorele, deci ce ar fi ascuns la o căutare se oprește și aici (422, cu numerele de ajutor). La ceva
    grav fără legătură cu familia, tutorii primesc alerta obișnuită, doar cu categoria.
    """
    if settings.tier < PROFILE_TIER:
        raise errors.forbidden(_ONLY_TIER_3)
    row = latest(db, settings.kid_id)
    if row is None:
        raise errors.not_found(_NONE_YET)
    checked = danger.assess(text)
    if checked.action is danger.DangerAction.UNCHECKED:
        raise errors.invalid(_REPLY_UNCHECKED)   # ca la căutări: ce nu e verificat nu ajunge la tutore
    if checked.action is not danger.DangerAction.SAVE:
        events.respond(db, settings.kid_id, [checked], now)
        db.commit()
        raise errors.invalid(_REPLY_HELP)
    row.reply = text.strip() or None
    log.info("kids.profile_reply kid_id=%s profile_id=%s", settings.kid_id, row.id)


def explanation(tier: int) -> list[str]:
    if tier <= 1:
        return [
            "Vatra ține minte ce filmulețe vezi.",
            "Pe telefon ține minte ce aplicații ai și câte minute le folosești.",
            "Când ceri voie, răspunde un om mare sau, uneori, un program.",
            "Le poate vedea și un om mare care are grijă de tine.",
            "Așa puteți vorbi despre ce îți place.",
        ]
    if tier == 2:
        return [
            "Vatra ține minte, cel mult 30 de zile, ce video-uri vezi, ce cauți, ce site-uri deschizi "
            "în browserul conectat și cât stai în fiecare aplicație de pe telefon.",
            "De pe telefon se văd aplicațiile și minutele lor, nu și ce faci în ele.",
            "Părintele care are grijă de zona ta poate vedea lista și poate șterge oricând istoricul.",
            "Vatra face un rezumat, cel mult o dată pe zi: la ce teme te-ai uitat, ce aplicații ai folosit și cât timp.",
            "Dacă părintele tău a pornit asta, când ceri voie îți răspunde uneori un program, după ce a scris el. "
            "Dacă mai ceri o dată, întrebarea ajunge la părinte.",
            "Rezumatul e ca să aveți despre ce vorbi. Nu e o notă și nu e o pedeapsă.",
        ]
    sources = "din cifre, din căutări și din aplicațiile folosite cel mai mult"
    if kids_settings.title_analysis:
        sources = "din cifre, din căutări, din titlurile video-urilor și din aplicațiile folosite cel mai mult"
    return [
        "Vatra ține cel mult 30 de zile ce video-uri vezi, ce cauți, ce site-uri deschizi în browserul conectat și cât "
        "stai în fiecare aplicație de pe telefon. Părintele care are grijă de zona ta le poate vedea și le poate șterge.",
        "De pe telefon se văd aplicațiile și minutele lor, în total și după ora 22:00, nu și ce faci în ele.",
        f"Profilul îl face un program, {sources}, fără numele tău. Poate greși.",
        "Vezi exact același profil ca părintele tău. Și el poate scrie câteva lucruri despre tine, ca programul să hotărască "
        "mai bine ce să-ți aprobe. Pe acelea nu le vezi aici, dar îl poți întreba.",
        "Dacă ceva nu e așa, scrie mai jos. Răspunsul tău îl citește și părintele.",
    ]
