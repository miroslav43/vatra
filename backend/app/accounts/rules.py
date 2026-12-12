"""Cum arată un nume de utilizator, o parolă și un cod de recuperare bune. Fără bază de date."""

from __future__ import annotations

import re
import secrets
import unicodedata

from app.family import errors
from app.family.membership import INVITE_ALPHABET

USERNAME_MIN, USERNAME_MAX = 3, 32
PASSWORD_MIN = 8
RECOVERY_LENGTH = 16             # 80 de biți: nu se poate ghici
_RECOVERY_GROUP = 4

_USERNAME = re.compile(rf"[a-z0-9][a-z0-9._-]{{{USERNAME_MIN - 2},{USERNAME_MAX - 2}}}[a-z0-9]")
_SEPARATORS = re.compile(r"[\s\-–]+")

_BAD_USERNAME = (
    f"Numele de utilizator are între {USERNAME_MIN} și {USERNAME_MAX} de caractere: litere fără diacritice, cifre, "
    "punct sau liniuță, și începe și se termină cu o literă sau o cifră."
)
_SHORT_PASSWORD = f"Parola are nevoie de cel puțin {PASSWORD_MIN} caractere."
_PASSWORD_IS_NAME = "Parola nu poate fi la fel ca numele de utilizator."


def normalize_username(raw: str) -> str:
    """„ Ioana ” și „ioana” sunt același cont."""
    return raw.strip().lower()


def normalize_password(raw: str) -> str:
    """„ă” scris de două tastaturi diferite trebuie să dea aceeași parolă. Spațiile rămân cum le-a scris omul."""
    return unicodedata.normalize("NFC", raw)


def checked_username(raw: str) -> str:
    username = normalize_username(raw)
    if _USERNAME.fullmatch(username) is None:
        raise errors.invalid(_BAD_USERNAME)
    return username


def checked_password(raw: str, username: str) -> str:
    password = normalize_password(raw)
    if len(password) < PASSWORD_MIN:
        raise errors.invalid(_SHORT_PASSWORD)
    if password.strip().lower() == username:
        raise errors.invalid(_PASSWORD_IS_NAME)
    return password


def new_recovery_code() -> str:
    """„K7M4-QX2P-…”: se notează pe hârtie, deci fără 0/O și 1/I."""
    code = "".join(secrets.choice(INVITE_ALPHABET) for _ in range(RECOVERY_LENGTH))
    return "-".join(code[start : start + _RECOVERY_GROUP] for start in range(0, RECOVERY_LENGTH, _RECOVERY_GROUP))


def normalize_recovery_code(raw: str) -> str:
    return _SEPARATORS.sub("", raw).upper()
