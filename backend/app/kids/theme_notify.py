"""Notificarea săptămânală opțională: „Profilul săptămânii are ceva de discutat”.

Oprită implicit; fiecare tutore o pornește doar pentru el (`kid_theme_notify`). Pleacă doar din profilul făcut
de worker (care se reface cel mult o dată pe zi), cel mult o dată la 7 zile pe tutore (`last_sent_at`), când o temă
grea a crescut mult față de săptămâna dinainte
(`profile_agent.rising_themes`). Textul e generic, fără numele copilului și fără temă, și așteaptă sfârșitul
orelor de liniște. Profilul refăcut de mână („Fă-l din nou acum”) nu trimite nimic: tutorele e deja în el.
Principiul 9: nicio notificare care aduce omul înapoi fără motiv.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import delete, or_, select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.db_kids import KidThemeNotify
from app.kids.access import KidAccess
from app.kids.profile_agent import rising_themes
from app.kids.profile_facts import WeekStats
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.theme_notify")

EVERY = timedelta(days=7)


def is_on(db: Session, access: KidAccess) -> bool:
    row = db.scalar(
        select(KidThemeNotify.kid_id).where(
            KidThemeNotify.kid_id == access.kid.id, KidThemeNotify.guardian_id == access.caller.id
        )
    )
    return row is not None


def set_on(db: Session, access: KidAccess, on: bool, now: datetime) -> None:
    kid_id, guardian_id = access.kid.id, access.caller.id
    if on:
        db.execute(
            insert(KidThemeNotify)
            .values(kid_id=kid_id, guardian_id=guardian_id, created_at=now)
            .on_conflict_do_nothing()
        )
    else:
        db.execute(
            delete(KidThemeNotify).where(KidThemeNotify.kid_id == kid_id, KidThemeNotify.guardian_id == guardian_id)
        )
    log.info("kids.theme_notify kid_id=%s guardian_id=%s on=%s", kid_id, guardian_id, on)


def notify_if_rising(db: Session, kid_id: str, stats: WeekStats, now: datetime) -> int:
    """După profilul săptămânal: anunță tutorii care au cerut-o, dacă o temă grea a crescut mult."""
    if not rising_themes(stats):
        return 0
    due = (
        KidThemeNotify.kid_id == kid_id,
        or_(KidThemeNotify.last_sent_at.is_(None), KidThemeNotify.last_sent_at <= now - EVERY),
    )
    wanted = set(db.scalars(select(KidThemeNotify.guardian_id).where(*due).with_for_update()))
    if not wanted:
        return 0
    sent = notify_guardians(db, kid_id, KidPush.KID_THEMES, now, only=wanted)
    db.execute(
        update(KidThemeNotify)
        .where(KidThemeNotify.kid_id == kid_id, KidThemeNotify.guardian_id.in_(wanted))
        .values(last_sent_at=now)
    )
    log.info("kids.theme_notify_sent kid_id=%s guardians=%d", kid_id, sent)
    return sent
