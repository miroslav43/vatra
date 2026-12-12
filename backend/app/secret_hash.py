"""Secretele alese de om (PIN, parolă): scrypt cu sare, ca hash-ul din bază să nu poată fi întors ușor.

Forma salvată: `scrypt$N$r$p$sare$hash` (hex). Parametrii stau în hash, deci costul poate crește fără ca
valorile deja salvate să se strice. Încercările sunt limitate de cine cheamă, nu aici.
"""

from __future__ import annotations

import hashlib
import hmac
import secrets

_SCHEME = "scrypt"
_N, _R = 2**14, 8          # ~16 MB pe încercare
_SALT_BYTES = 16
_KEY_BYTES = 32


def _derive(value: str, salt: bytes, n: int, r: int, p: int) -> bytes:
    return hashlib.scrypt(value.encode(), salt=salt, n=n, r=r, p=p, dklen=_KEY_BYTES)


def hash_secret(value: str, *, p: int = 1) -> str:
    """`p` înmulțește timpul, nu și memoria."""
    salt = secrets.token_bytes(_SALT_BYTES)
    return f"{_SCHEME}${_N}${_R}${p}${salt.hex()}${_derive(value, salt, _N, _R, p).hex()}"


def verify_secret(value: str, stored: str | None) -> bool:
    """False și pentru un hash lipsă sau stricat; comparația e în timp constant."""
    try:
        scheme, n, r, p, salt, expected = (stored or "").split("$")
        if scheme != _SCHEME:
            return False
        actual = _derive(value, bytes.fromhex(salt), int(n), int(r), int(p))
        return hmac.compare_digest(actual, bytes.fromhex(expected))
    except ValueError:
        return False
