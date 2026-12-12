"""Verificarea aplicațiilor noi, în fiecare minut (`worker/kids_phone_job.py`), doar la copiii cu agentul pornit.

Pentru fiecare: pagina din Google Play, apoi regulile care nu au nevoie de AI, apoi judecătorul. Doar un „nu” clar
oprește ceva, cu motiv în jurnal și cu „Întoarce”; un „da” nu scrie nicio decizie, fiindcă aplicația era deja deschisă.
Cât nu știm, aplicația rămâne deschisă și neverificată. Cât gândește modelul nu e deschisă nicio tranzacție, deci înainte
de scriere se verifică totul din nou. Nimic despre aplicații nu se loghează, doar câte s-au verificat.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.contracts_agent import AgentActionKind
from app.contracts_kids import TargetKind
from app.contracts_phone import AppCategory
from app.db import Member
from app.db_kids import KidSettings
from app.db_phone import APP_REASON_LENGTH, AppItem, KidApp
from app.kids import danger
from app.kids.access import KidAccess, still_open
from app.kids.agent import act, context, judge, settings
from app.kids.agent.facts import collect
from app.kids.agent.judge import Judgement, Verdict
from app.kids.phone import apps, catalog
from app.kids.phone.catalog import AppInfo
from app.kids.youtube_api import TtlCache

log = logging.getLogger("vatra.kids.phone")

MAX_PER_RUN = 20
MAX_FAILURES = 2          # la rând: rețeaua sau modelul nu merg, deci restul așteaptă turul următor
MAX_TRIES = 3             # după atâtea încercări fără răspuns de la model, hotărăște părintele
_CALM_PEGI = (3, 7)
_CALM = (AppCategory.TOOLS.value, AppCategory.LEARNING.value)
_TALKING = (AppCategory.SOCIAL.value, AppCategory.COMMUNICATION.value)

_NO_PAGE = "Nu are pagină în Google Play, deci nu putem afla ce face și pentru ce vârstă e."
_UNSURE = "Nu am aflat destul despre aplicația aceasta ca să spunem dacă se potrivește."
_YOU_DECIDE = "Aici copilul poate vorbi și cu familia sau cu prietenii, așa că hotărăști tu."

_rest: TtlCache[bool] = TtlCache(ttl_s=60 * 60, max_items=5000)
_tries: TtlCache[int] = TtlCache(ttl_s=24 * 60 * 60, max_items=5000)


@dataclass(frozen=True)
class _Found:
    """Ce a ieșit. `deny`: decizia de scris; fără ea, doar starea aplicației se schimbă."""

    state: str
    reason: str | None = None
    deny: Judgement | None = None


def run(db: Session, kid: Member, now: datetime) -> int | None:
    """Un tur pentru un copil; întoarce câte a verificat, None dacă agentul nu lucrează aici. Face commit după fiecare."""
    kid_settings = db.get(KidSettings, kid.id)
    if kid_settings is None or settings.working(db, kid.id) is None:
        return None
    access = KidAccess(kid=kid, settings=kid_settings, caller=kid)
    if not access.notice_seen:
        return None
    waiting = db.execute(
        select(KidApp.package, KidApp.title, KidApp.system)
        .where(KidApp.kid_id == kid.id, KidApp.state == apps.NEW, KidApp.installed.is_(True), *apps.undecided())
        .order_by(KidApp.first_seen_at, KidApp.package)
    ).all()
    db.commit()
    done = tried = failures = 0
    for package, title, system in waiting:
        if tried >= MAX_PER_RUN or failures >= MAX_FAILURES:
            break
        if catalog.resting(package) or _rest.get(f"{kid.id}:{package}"):
            continue
        tried += 1
        profile = _profile_at(db, kid.id)
        found = _check(db, access, package, title, system, now)
        failures = 0 if found is not None else failures + 1
        done += found is not None and _save(db, access, package, found, profile, now)
    if tried:
        log.info("kids.phone_verified kid_id=%s waiting=%d tried=%d done=%d", kid.id, len(waiting), tried, done)
    return done


def _check(db: Session, access: KidAccess, package: str, title: str, system: bool, now: datetime) -> _Found | None:
    """Regulile, în ordinea din WP-K2. None = nu știm acum; se mai încearcă."""
    if apps.is_protected(package):
        return _Found(apps.OK)
    info = catalog.info(db, package, now)
    db.commit()
    if info is None:
        return None
    if apps.is_help_app(package, title) or apps.is_help_app(package, info.title or ""):
        return _Found(apps.PRIVATE)
    if not info.found:
        return _Found(apps.OK) if system else _Found(apps.CHECK, _NO_PAGE)
    if _is_calm(info):
        return _Found(apps.OK)
    known = context.build(db, access.kid.id, access.settings.tier)
    db.commit()
    if known is None:
        return None
    judged = judge.judge(known, collect(db, TargetKind.APP, package, now))
    if judged is judge.ASK:       # nu un răspuns nesigur, ci niciun răspuns
        return _no_answer(f"{access.kid.id}:{package}")
    return _found(judged, info)


def _is_calm(info: AppInfo) -> bool:
    """Unelte, muzică sau învățare, pentru orice vârstă. Una care vorbește despre abuz o citește totuși modelul."""
    calm = info.category in _CALM or info.genre == catalog.MUSIC
    return calm and info.pegi in _CALM_PEGI and not danger.hides_title(info.description or "")


def _no_answer(key: str) -> _Found | None:
    """Modelul e oprit sau a greșit: mai încercăm peste o oră, de trei ori, apoi întrebăm părintele."""
    tries = (_tries.get(key) or 0) + 1
    _tries.put(key, tries)
    if tries >= MAX_TRIES:
        return _Found(apps.CHECK, _UNSURE)
    _rest.put(key, True)
    return None


def _found(judged: Judgement, info: AppInfo) -> _Found:
    if judged.verdict is Verdict.HELP:
        return _Found(apps.PRIVATE)
    if judged.verdict is Verdict.ALLOW:
        return _Found(apps.OK)
    if judged.verdict is Verdict.ASK:
        return _Found(apps.CHECK, judged.reason or _UNSURE)
    if info.category in _TALKING and info.pegi != catalog.ADULT_PEGI:
        return _Found(apps.CHECK, f"{judged.reason} {_YOU_DECIDE}")
    return _Found(apps.CHECK, deny=judged)


def _save(
    db: Session, access: KidAccess, package: str, found: _Found, profile: datetime | None, now: datetime
) -> bool:
    """Scrie doar dacă, între timp, nu s-a schimbat nimic: zona, agentul, profilul părintelui sau chiar aplicația."""
    kid_id = access.kid.id
    if not still_open(db, access) or settings.working(db, kid_id) is None or _profile_at(db, kid_id) != profile:
        db.rollback()
        return False
    # Aceeași ordine de blocare ca la raport și la orice decizie: copilul, setările, apoi aplicația.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    mine = (KidApp.kid_id == kid_id, KidApp.package == package, KidApp.state == apps.NEW)
    if db.scalar(select(KidApp.package).where(*mine).with_for_update()) is None:
        db.rollback()
        return False
    if found.state == apps.PRIVATE:
        apps.hide(db, kid_id, [package])
    elif found.deny is not None:
        act.decide(db, kid_id, TargetKind.APP, package, found.deny, AgentActionKind.DENY, now)
    reason = found.reason[:APP_REASON_LENGTH] if found.reason else None
    db.execute(update(KidApp).where(*mine).values(state=found.state, reason=reason, checked_at=now))
    db.commit()
    return True


def _profile_at(db: Session, kid_id: str) -> datetime | None:
    row = context.parent_row(db, kid_id)
    return row.updated_at if row is not None else None


def refresh(db: Session, now: datetime) -> int:
    """Paginile mai vechi de 30 de zile ale aplicațiilor încă instalate. Vârstă sau fel nou → se verifică din nou."""
    old = db.execute(
        select(AppItem.package, AppItem.pegi, AppItem.genre)
        .where(
            AppItem.fetched_at < now - catalog.REFRESH_AFTER,
            AppItem.package.in_(select(KidApp.package).where(KidApp.installed.is_(True))),
        )
        .order_by(AppItem.fetched_at)
        .limit(MAX_PER_RUN)
    ).all()
    db.commit()
    for package, pegi, genre in old:
        info = catalog.info(db, package, now)
        if info is not None and (info.pegi, info.genre) != (pegi, genre):
            apps.recheck(db, KidApp.package == package)
        db.commit()
    return len(old)
