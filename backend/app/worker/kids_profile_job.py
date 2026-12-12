"""Profilurile făcute de AI, pe un fir separat al worker-ului (ca `onjn_job.py`).

La fiecare KIDS_PROFILE_HOURS (0 = oprit) caută copiii informați, cu activitate în ultimele 7 zile. Profilul se reface
cel mult o dată pe zi, și doar dacă au apărut date după cel de acum. Cine nu are destule date mai așteaptă.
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
    from sqlalchemy import func, or_, select  # importurile cu baza: după init_db

    from app.contracts_kids import NOTICE_VERSION
    from app.db import Member, session_scope, utcnow
    from app.db_kids import KidEvent, KidProfile, KidSettings
    from app.db_phone import KidAppUsage, KidPhoneState
    from app.family.errors import FamilyError
    from app.kids.access import day_start, family_zone
    from app.kids.agent import compare
    from app.kids.profile_facts import WEEK
    from app.kids.profile_store import generate

    now = utcnow()
    with session_scope() as db:
        kid_ids = db.scalars(
            select(KidSettings.kid_id).where(
                KidSettings.notice_version >= NOTICE_VERSION,
                or_(
                    select(KidEvent.seq)
                    .where(KidEvent.kid_id == KidSettings.kid_id, KidEvent.at > now - WEEK)
                    .exists(),
                    select(KidAppUsage.kid_id)
                    .where(KidAppUsage.kid_id == KidSettings.kid_id, KidAppUsage.day > (now - WEEK).date())
                    .exists(),
                ),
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
                last = db.scalar(select(func.max(KidProfile.created_at)).where(KidProfile.kid_id == kid_id))
                latest = (
                    db.scalar(select(func.max(KidEvent.at)).where(KidEvent.kid_id == kid_id)),
                    db.scalar(select(func.max(KidPhoneState.reported_at)).where(KidPhoneState.kid_id == kid_id)),
                )
                newest = max((moment for moment in latest if moment is not None), default=None)
                today = day_start(now, family_zone(db, kid))
                if last is not None and (last >= today or newest is None or newest <= last):
                    continue
                generate(db, kid, settings, utcnow(), notify=True)
                db.commit()
                compare.refresh(db, kid_id)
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
