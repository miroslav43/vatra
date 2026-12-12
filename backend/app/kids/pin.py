"""PIN-ul pentru „Pauză pentru adulți”, salvat ca scrypt (`app/secret_hash.py`). Încercările le limitează ruta."""

from __future__ import annotations

from app.secret_hash import hash_secret, verify_secret


def hash_pin(pin: str) -> str:
    return hash_secret(pin)


def verify_pin(pin: str, pin_hash: str | None) -> bool:
    return verify_secret(pin, pin_hash)
