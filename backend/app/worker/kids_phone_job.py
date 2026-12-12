"""Verificarea aplicațiilor de pe telefoanele copiilor, pe un fir separat al worker-ului.

Se trezește în fiecare minut, ca o aplicație nou instalată să fie verificată repede. Paginile din Google Play și modelul
răspund uneori greu, de aceea nu stă pe firul altei treburi. Ce e de făcut știe `kids/phone/verify.py`. KIDS_AGENT=false
îl oprește cu totul: atunci nicio aplicație nu se verifică, dar tutorele le vede și le poate opri în continuare.
"""

from __future__ import annotations

import logging
import threading
import traceback

from app.config_kids import kids_settings

log = logging.getLogger("vatra.worker.kids_phone")

FIRST_RUN_DELAY_S = 45.0
INTERVAL_S = 60.0


def run_once(stop: threading.Event | None = None) -> int:
    """Un tur prin copiii cu agentul pornit; întoarce câte aplicații a verificat."""
    from sqlalchemy import select  # importurile cu baza: după init_db

    from app.db import Member, session_scope, utcnow
    from app.db_agent import KidAgentSettings
    from app.kids.phone import verify

    with session_scope() as db:
        enabled = db.scalars(select(KidAgentSettings.kid_id).where(KidAgentSettings.enabled.is_(True))).all()
    done = failed = 0
    for kid_id in enabled:
        if stop is not None and stop.is_set():
            return done

        def work(db, kid_id=kid_id):
            kid = db.get(Member, kid_id)
            return verify.run(db, kid, utcnow()) if kid is not None else None

        checked = _safely(work)
        failed += checked is _FAILED
        done += checked if isinstance(checked, int) else 0
    refreshed = _safely(lambda db: verify.refresh(db, utcnow()))
    failed += refreshed is _FAILED
    if done or failed or refreshed:      # un rând pe minut fără nimic de spus ar acoperi restul logului
        log.info(
            "worker.kids_phone enabled=%d done=%d refreshed=%d failed=%d",
            len(enabled), done, refreshed if isinstance(refreshed, int) else 0, failed,
        )
    return done


_FAILED = object()


def _safely(action):
    """Fiecare pas în sesiunea lui; o eroare la un copil nu îi oprește pe ceilalți."""
    from app.db import session_scope

    try:
        with session_scope() as db:
            return action(db)
    except Exception as exc:  # noqa: BLE001
        _log_failure(exc)
        return _FAILED


def _log_failure(exc: Exception) -> None:
    # Fără mesajul excepției (poate conține date); doar tipul și cadrele.
    log.error(
        "worker.kids_phone_failed type=%s\n%s",
        type(exc).__name__,
        "".join(traceback.format_tb(exc.__traceback__)),
    )


def _loop(stop: threading.Event) -> None:
    if stop.wait(FIRST_RUN_DELAY_S):
        return
    while True:
        try:
            run_once(stop)
        except Exception as exc:  # noqa: BLE001 - firul nu se oprește la o eroare
            _log_failure(exc)
        if stop.wait(INTERVAL_S):
            return


def start(stop: threading.Event) -> threading.Thread | None:
    if not kids_settings.agent:
        log.info("worker.kids_phone disabled=1")
        return None
    thread = threading.Thread(target=_loop, args=(stop,), name="kids-phone", daemon=True)
    thread.start()
    log.info("worker.kids_phone started interval_s=%d", INTERVAL_S)
    return thread
