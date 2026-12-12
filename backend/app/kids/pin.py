"""PIN-ul pentru „Pauză pentru adulți”: scrypt cu sare, ca hash-ul din bază să nu poată fi întors ușor.

Forma salvată: `scrypt$N$r$p$sare$hash` (hex). Încercările sunt limitate de rută, nu aici.
"""

from __future__ import annotations

import hashlib
import hmac
import secrets

_SCHEME = "scrypt"
_N, _R, _P = 2**14, 8, 1   # ~16 MB și câteva zeci de ms pe încercare
_SALT_BYTES = 16
_KEY_BYTES = 32


def _derive(pin: str, salt: bytes, n: int, r: int, p: int) -> bytes:
    return hashlib.scrypt(pin.encode(), salt=salt, n=n, r=r, p=p, dklen=_KEY_BYTES)


def hash_pin(pin: str) -> str:
    salt = secrets.token_bytes(_SALT_BYTES)
    return f"{_SCHEME}${_N}${_R}${_P}${salt.hex()}${_derive(pin, salt, _N, _R, _P).hex()}"


def verify_pin(pin: str, pin_hash: str | None) -> bool:
    """False și pentru un hash lipsă sau stricat; comparația e în timp constant."""
    try:
        scheme, n, r, p, salt, expected = (pin_hash or "").split("$")
        if scheme != _SCHEME:
            return False
        actual = _derive(pin, bytes.fromhex(salt), int(n), int(r), int(p))
        return hmac.compare_digest(actual, bytes.fromhex(expected))
    except ValueError:
        return False
