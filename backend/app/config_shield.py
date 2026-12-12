"""Configurarea scutului din coloana „Țintă”: sincronizarea listei ONJN și recenzia contestațiilor.

Stă separat de `app/config.py`, ca să nu se amestece cu restul setărilor; aceleași reguli:
doar variabile de mediu, o valoare greșită oprește procesul cu un mesaj clar.

- `ONJN_LIST_URL`: de unde se descarcă lista neagră ONJN (implicit URL-ul oficial);
- `ONJN_SYNC_HOURS`: la câte ore o descarcă worker-ul (implicit 24; 0 = oprit);
- `REVIEW_TOKEN`: tokenul recenzentului (antetul `Authorization: Bearer`); gol = rutele
  `/v1/review/*` răspund 404.
"""

from __future__ import annotations

import os
from dataclasses import dataclass
from urllib.parse import urlsplit

from app.config import ConfigError

DEFAULT_ONJN_LIST_URL = (
    "https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/BlackList/Lista-neagra.txt"
)
DEFAULT_ONJN_SYNC_HOURS = 24.0
REVIEW_TOKEN_MIN_LENGTH = 32
REVIEW_TOKEN_MAX_LENGTH = 256
_PRINTABLE_MIN, _PRINTABLE_MAX = 0x21, 0x7E  # ASCII vizibil, fără spațiu


@dataclass(frozen=True)
class ShieldSettings:
    onjn_list_url: str
    onjn_sync_hours: float  # 0 = sincronizarea automată e oprită
    review_token: str | None  # None = recenzia e oprită (404)

    @property
    def onjn_sync_enabled(self) -> bool:
        return self.onjn_sync_hours > 0

    @property
    def review_enabled(self) -> bool:
        return self.review_token is not None


def _env(name: str) -> str | None:
    raw = os.environ.get(name)
    return raw.strip() if raw is not None and raw.strip() else None


def _list_url() -> str:
    url = _env("ONJN_LIST_URL") or DEFAULT_ONJN_LIST_URL
    parts = urlsplit(url)
    if parts.scheme != "https" or not parts.hostname:
        raise ConfigError("ONJN_LIST_URL trebuie să fie o adresă https:// completă")
    return url


def _sync_hours() -> float:
    raw = _env("ONJN_SYNC_HOURS")
    if raw is None:
        return DEFAULT_ONJN_SYNC_HOURS
    try:
        hours = float(raw)
    except ValueError as exc:
        raise ConfigError(f"ONJN_SYNC_HOURS trebuie să fie un număr de ore, nu {raw!r}") from exc
    if hours < 0 or hours != hours:  # NaN
        raise ConfigError(f"ONJN_SYNC_HOURS trebuie să fie 0 (oprit) sau mai mare, nu {raw!r}")
    return hours


def _review_token() -> str | None:
    token = _env("REVIEW_TOKEN")
    if token is None:
        return None
    printable = all(_PRINTABLE_MIN <= ord(char) <= _PRINTABLE_MAX for char in token)
    if not REVIEW_TOKEN_MIN_LENGTH <= len(token) <= REVIEW_TOKEN_MAX_LENGTH or not printable:
        raise ConfigError(
            f"REVIEW_TOKEN trebuie să aibă între {REVIEW_TOKEN_MIN_LENGTH} și "
            f"{REVIEW_TOKEN_MAX_LENGTH} caractere ASCII, fără spații (de ex. openssl rand -hex 32)"
        )
    return token


def load_shield_settings() -> ShieldSettings:
    return ShieldSettings(
        onjn_list_url=_list_url(),
        onjn_sync_hours=_sync_hours(),
        review_token=_review_token(),
    )


shield_settings = load_shield_settings()
