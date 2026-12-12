"""Procesul de lucru: o buclă la fiecare secundă peste tabelul `outbox`.

Pornire: `python -m app.worker.main`. La fiecare pas ia rândurile scadente, câte unul pe
tranzacție, cu `FOR UPDATE SKIP LOCKED` (vezi `worker/outbox.py`): PUSH prin FCM, cu
reîncercări, și ESCALATE către următorul om de sprijin. Heartbeat în log la 60 s.
Pe fire separate: sincronizarea listei ONJN (`worker/onjn_job.py`, ONJN_SYNC_HOURS), curățenia zilnică
a zonei copilului (`worker/kids_job.py`), profilurile ei (`worker/kids_profile_job.py`), agentul ei
(`worker/kids_agent_job.py`) și aplicațiile de pe telefoanele copiilor (`worker/kids_phone_job.py`).
"""

from __future__ import annotations

import logging
import signal
import sys
import threading
import time
import traceback
from types import FrameType

from app.config import ConfigError, settings

TICK_SECONDS = 1.0
HEARTBEAT_SECONDS = 60.0
# Cel mult atâtea rânduri pe pas, ca oprirea (SIGTERM) să fie promptă.
MAX_ROWS_PER_TICK = 50
EXIT_CONFIG_ERROR = 2
LOG_FORMAT = "%(asctime)s %(levelname)s %(name)s %(message)s"
_QUIET_LOGGERS = ("httpx", "httpcore")

log = logging.getLogger("vatra.worker")
_stop = threading.Event()


def _configure_logging() -> None:
    logging.basicConfig(level=logging.INFO, format=LOG_FORMAT)
    for name in _QUIET_LOGGERS:
        logging.getLogger(name).setLevel(logging.WARNING)


def _request_stop(signum: int, _frame: FrameType | None) -> None:
    log.info("worker.stopping signal=%d", signum)
    _stop.set()


def _tick() -> None:
    """Un pas al buclei: rândurile PENDING scadente din outbox, câte unul pe tranzacție."""
    from app.worker.outbox import process_next  # după init_db și verificarea mediului

    for _ in range(MAX_ROWS_PER_TICK):
        if _stop.is_set() or not process_next():
            return


def run() -> None:
    from app.db import init_db  # după verificarea variabilelor de mediu
    from app.worker import kids_agent_job, kids_job, kids_phone_job, kids_profile_job, onjn_job

    init_db()
    signal.signal(signal.SIGTERM, _request_stop)
    signal.signal(signal.SIGINT, _request_stop)
    log.info("worker.started tick_s=%.1f", TICK_SECONDS)
    onjn_job.start(_stop)  # lista ONJN, pe un fir separat (ONJN_SYNC_HOURS)
    kids_job.start(_stop)  # zona copilului: istoricul vechi, datele YouTube, codurile expirate
    kids_profile_job.start(_stop)  # zona copilului: profilurile (KIDS_PROFILE_HOURS)
    kids_agent_job.start(_stop)  # zona copilului: agentul, din oră în oră (KIDS_AGENT)
    kids_phone_job.start(_stop)  # zona copilului: aplicațiile noi de pe telefon, în fiecare minut (KIDS_AGENT)

    ticks = 0
    last_heartbeat = time.monotonic()
    while not _stop.is_set():
        started = time.monotonic()
        try:
            _tick()
        except Exception as exc:  # noqa: BLE001 - bucla nu se oprește la o eroare
            # Fără mesajul excepției (poate conține date); doar tipul și cadrele.
            log.error(
                "worker.tick_failed type=%s\n%s",
                type(exc).__name__,
                "".join(traceback.format_tb(exc.__traceback__)),
            )
        ticks += 1
        now = time.monotonic()
        if now - last_heartbeat >= HEARTBEAT_SECONDS:
            log.info("worker.heartbeat ticks=%d last_tick_ms=%d", ticks, (now - started) * 1000)
            last_heartbeat = now
        _stop.wait(TICK_SECONDS)
    log.info("worker.stopped ticks=%d", ticks)


def main() -> None:
    _configure_logging()
    try:
        settings.require_api()
    except ConfigError as exc:
        log.error("worker.config_error %s", exc)
        sys.exit(EXIT_CONFIG_ERROR)
    run()


if __name__ == "__main__":
    main()
