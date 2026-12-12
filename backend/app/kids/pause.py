"""„Pauză pentru adulți”: un adult folosește televizorul sau browserul copilului, cu PIN, 2 ore.

Cât ține, pe dispozitivul acela nu se aplică nicio limită și nu se salvează nimic.
"""

from __future__ import annotations

import logging
import threading
from datetime import datetime, timedelta

from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_kids import ADULT_PAUSE_MINUTES
from app.db_kids import KidDevice
from app.family import errors
from app.kids.access import KidAccess
from app.kids.pin import verify_pin

log = logging.getLogger("vatra.kids.pause")

_NO_PIN = "Nu există încă un PIN. Un părinte îl poate alege din „Copiii mei”."
_WRONG_PIN = "PIN-ul nu este corect."
_TOO_MANY = "Prea multe încercări. Mai încearcă peste 15 minute."
_TOO_MANY_TODAY = "Prea multe încercări azi. Un părinte poate alege alt PIN din „Copiii mei”."

_failures = SlidingWindowLimiter(limit=5, window_s=15 * 60)
# Și pe copil: cu contul lui, ar putea intra mereu de pe alt dispozitiv, ca să încerce mai departe.
_failures_kid = SlidingWindowLimiter(limit=30, window_s=24 * 60 * 60)
# O singură verificare deodată: altfel, cereri trimise în paralel ar trece toate de limită.
_verify_lock = threading.Lock()


def is_paused(device: KidDevice | None, now: datetime) -> bool:
    return device is not None and device.paused_until is not None and device.paused_until > now


def start(db: Session, access: KidAccess, device: KidDevice, pin: str, now: datetime) -> datetime:
    check_pin(access, device.device_id, pin)
    device.paused_until = now + timedelta(minutes=ADULT_PAUSE_MINUTES)
    db.flush()
    log.info("kids.pause_started kid_id=%s device_id=%s", access.kid.id, device.device_id)
    return device.paused_until


def pin_changed(kid_id: str) -> None:
    """PIN nou: încercările de până acum nu mai contează."""
    _failures_kid.forget(kid_id)


def check_pin(access: KidAccess, device_id: str, pin: str) -> None:
    """409 fără PIN setat, 403 la PIN greșit, 429 după 5 greșeli în 15 minute pe dispozitiv sau 30 pe zi pe copil."""
    if not access.settings.pin_hash:
        raise errors.conflict(_NO_PIN)
    with _verify_lock:
        if _failures.blocked(device_id):
            raise errors.too_many(_TOO_MANY)
        if _failures_kid.blocked(access.kid.id):
            raise errors.too_many(_TOO_MANY_TODAY)
        if not verify_pin(pin, access.settings.pin_hash):
            _failures.hit(device_id)
            _failures_kid.hit(access.kid.id)
            log.info("kids.pin_refused device_id=%s", device_id)
            raise errors.forbidden(_WRONG_PIN)


def end(db: Session, device: KidDevice) -> None:
    device.paused_until = None
    db.flush()
    log.info("kids.pause_ended device_id=%s", device.device_id)
