"""Agentul familiei, pe un fir separat al worker-ului: verificarea zilnică și notificarea de seară.

Se trezește din oră în oră; `kids/agent/daily.py` știe ce e de făcut acum pentru fiecare copil. Profilurile le face
`kids_profile_job.py`, iar comparația lor se reîncearcă aici. KIDS_AGENT=false îl oprește cu totul.
"""

from __future__ import annotations

import logging
import threading
import traceback

from app.config_kids import kids_settings

log = logging.getLogger("vatra.worker.kids_agent")

FIRST_RUN_DELAY_S = 180.0
INTERVAL_S = 3600.0


def run_once(stop: threading.Event | None = None) -> int:
    """Un tur prin copiii cu agentul pornit; întoarce câte decizii a luat."""
    from sqlalchemy import select  # importurile cu baza: după init_db

    from app.db import Member, session_scope, utcnow
    from app.db_agent import KidAgentSettings, KidParentProfile
    from app.kids.agent import compare, daily

    with session_scope() as db:
        enabled = db.scalars(select(KidAgentSettings.kid_id).where(KidAgentSettings.enabled.is_(True))).all()
        described = db.scalars(select(KidParentProfile.kid_id)).all()
    made = worked = told = failed = 0
    for kid_id in described:
        failed += _safely(lambda db, kid_id=kid_id: compare.refresh(db, kid_id)) is _FAILED
    for kid_id in enabled:
        if stop is not None and stop.is_set():
            break

        def work(db, kid_id=kid_id):
            kid = db.get(Member, kid_id)
            return daily.run(db, kid, utcnow()) if kid is not None else None

        def tell(db, kid_id=kid_id):
            kid = db.get(Member, kid_id)
            return kid is not None and daily.digest(db, kid, utcnow())

        done, sent = _safely(work), _safely(tell)
        failed += (done is _FAILED) + (sent is _FAILED)
        if isinstance(done, int):
            worked, made = worked + 1, made + done
        told += sent is True
    log.info(
        "worker.kids_agent enabled=%d worked=%d made=%d told=%d failed=%d", len(enabled), worked, made, told, failed
    )
    return made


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
        "worker.kids_agent_failed type=%s\n%s",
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
        log.info("worker.kids_agent disabled=1")
        return None
    thread = threading.Thread(target=_loop, args=(stop,), name="kids-agent", daemon=True)
    thread.start()
    log.info("worker.kids_agent started interval_s=%d", INTERVAL_S)
    return thread
