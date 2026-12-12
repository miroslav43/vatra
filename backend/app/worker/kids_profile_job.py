"""Profilurile săptămânale ale copiilor, pe un fir separat al worker-ului (ca `onjn_job.py`).

La fiecare KIDS_PROFILE_HOURS (0 = oprit) caută copiii informați, cu activitate în ultimele 7 zile și fără
profil pe săptămâna asta. Cine nu are destule date mai așteaptă, până la verificarea următoare.
"""

from __future__ import annotations

import logging
import threading
import traceback

from app.config_kids import kids_settings

log = logging.getLogger("vatra.worker.kids_profile")

FIRST_RUN_DELAY_S = 90.0
SECONDS_PER_HOUR = 3600.0


def run_once(stop: threading.Event | None = None) -> int:
    """Face profilurile scadente, câte unul pe tranzacție; întoarce câte a făcut."""
    from sqlalchemy import select  # importurile cu baza: după init_db

    from app.contracts_kids import NOTICE_VERSION
    from app.db import Member, session_scope, utcnow
    from app.db_kids import KidEvent, KidProfile, KidSettings
    from app.family.errors import FamilyError
    from app.kids.profile_facts import WEEK
    from app.kids.profile_store import generate, week_start

    now = utcnow()
    with session_scope() as db:
        kid_ids = db.scalars(
            select(KidSettings.kid_id).where(
                KidSettings.notice_version >= NOTICE_VERSION,
                select(KidEvent.seq)
                .where(KidEvent.kid_id == KidSettings.kid_id, KidEvent.at > now - WEEK)
                .exists(),
            )
        ).all()
    made = waiting = failed = 0
    for kid_id in kid_ids:
        if stop is not None and stop.is_set():
            break
        try:
            with session_scope() as db:
                kid, settings = db.get(Member, kid_id), db.get(KidSettings, kid_id)
                if kid is None or settings is None:
                    continue
                monday = week_start(db, kid, now)
                if db.scalar(
                    select(KidProfile.id).where(KidProfile.kid_id == kid_id, KidProfile.week_start == monday)
                ):
                    continue
                generate(db, kid, settings, utcnow(), notify=True)
            made += 1
        except FamilyError:
            waiting += 1   # încă nu sunt destule date
        except Exception as exc:  # noqa: BLE001 - un copil nu îi oprește pe ceilalți
            failed += 1
            _log_failure(exc)
    log.info("worker.kids_profile checked=%d made=%d waiting=%d failed=%d", len(kid_ids), made, waiting, failed)
    return made


def _log_failure(exc: Exception) -> None:
    # Fără mesajul excepției (poate conține date); doar tipul și cadrele.
    log.error(
        "worker.kids_profile_failed type=%s\n%s",
        type(exc).__name__,
        "".join(traceback.format_tb(exc.__traceback__)),
    )


def _loop(stop: threading.Event, interval_s: float) -> None:
    if stop.wait(min(FIRST_RUN_DELAY_S, interval_s)):
        return
    while True:
        try:
            run_once(stop)
        except Exception as exc:  # noqa: BLE001 - firul nu se oprește la o eroare
            _log_failure(exc)
        if stop.wait(interval_s):
            return


def start(stop: threading.Event) -> threading.Thread | None:
    """Pornește firul; None dacă KIDS_PROFILE_HOURS=0."""
    if kids_settings.profile_hours <= 0:
        log.info("worker.kids_profile disabled=1")
        return None
    interval_s = kids_settings.profile_hours * SECONDS_PER_HOUR
    thread = threading.Thread(target=_loop, args=(stop, interval_s), name="kids-profile", daemon=True)
    thread.start()
    log.info("worker.kids_profile started interval_s=%d", interval_s)
    return thread
