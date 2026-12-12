"""Sincronizarea ONJN în worker: un fir separat, ca bucla outbox să nu aștepte descărcarea.

Prima rulare la un minut după pornire (sau mai devreme, dacă intervalul e mai scurt), apoi la
fiecare ONJN_SYNC_HOURS; 0 = oprit. Firul se oprește la același eveniment ca bucla principală.
"""

from __future__ import annotations

import logging
import threading
import traceback

from app.config_shield import shield_settings

log = logging.getLogger("vatra.worker.onjn")

FIRST_RUN_DELAY_S = 60.0
SECONDS_PER_HOUR = 3600.0


def _run_safely() -> None:
    from app.shield.onjn_sync import run_once  # după init_db

    try:
        run_once()
    except Exception as exc:  # noqa: BLE001 - firul nu se oprește la o eroare
        # Fără mesajul excepției (poate conține date); doar tipul și cadrele.
        log.error(
            "worker.onjn_sync_failed type=%s\n%s",
            type(exc).__name__,
            "".join(traceback.format_tb(exc.__traceback__)),
        )


def _loop(stop: threading.Event, interval_s: float) -> None:
    if stop.wait(min(FIRST_RUN_DELAY_S, interval_s)):
        return
    while True:
        _run_safely()
        if stop.wait(interval_s):
            return


def start(stop: threading.Event) -> threading.Thread | None:
    """Pornește firul de sincronizare; None dacă ONJN_SYNC_HOURS=0."""
    if not shield_settings.onjn_sync_enabled:
        log.info("worker.onjn_sync disabled=1")
        return None
    interval_s = shield_settings.onjn_sync_hours * SECONDS_PER_HOUR
    thread = threading.Thread(target=_loop, args=(stop, interval_s), name="onjn-sync", daemon=True)
    thread.start()
    log.info("worker.onjn_sync started interval_s=%d", interval_s)
    return thread
