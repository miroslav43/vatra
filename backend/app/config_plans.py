"""Setarea planului comun: după câte zile vine întrebarea „A ajutat planul?”.

`PLAN_QUESTION_DAYS` (env): implicit 7, adică o săptămână după ce planul a pornit; în demo se pune 0.
Un modul separat de `app/config.py`, ca să nu se atingă fișierul comun.
"""

from __future__ import annotations

import os

from app.config import ConfigError

DEFAULT_PLAN_QUESTION_DAYS = 7
MAX_PLAN_QUESTION_DAYS = 365


def _question_days() -> int:
    raw = (os.environ.get("PLAN_QUESTION_DAYS") or "").strip()
    if not raw:
        return DEFAULT_PLAN_QUESTION_DAYS
    try:
        value = int(raw)
    except ValueError as exc:
        raise ConfigError(f"PLAN_QUESTION_DAYS trebuie să fie un număr întreg de zile, nu {raw!r}") from exc
    if not 0 <= value <= MAX_PLAN_QUESTION_DAYS:
        raise ConfigError(f"PLAN_QUESTION_DAYS trebuie să fie între 0 și {MAX_PLAN_QUESTION_DAYS}, nu {raw!r}")
    return value


PLAN_QUESTION_DAYS: int = _question_days()
