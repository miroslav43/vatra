"""Procesul de lucru: o buclă la fiecare secundă peste tabelul `outbox`.

Pornire: `python -m app.worker.main`. Deocamdată doar un heartbeat la 60 s;
WP-A1 adaugă trimiterea PUSH (FCM) și escaladările ESCALATE în `_tick()`.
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
    """Un pas al buclei. WP-A1: rândurile PENDING din outbox, cu FOR UPDATE SKIP LOCKED."""


def run() -> None:
    from app.db import init_db  # după verificarea variabilelor de mediu

    init_db()
    signal.signal(signal.SIGTERM, _request_stop)
    signal.signal(signal.SIGINT, _request_stop)
    log.info("worker.started tick_s=%.1f", TICK_SECONDS)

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
