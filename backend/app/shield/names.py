"""Numele de domeniu: cheia din `domain_verdicts`, sufixele pentru potrivire, eticheta din log."""

from __future__ import annotations

import hashlib
import hmac
import re
import secrets

from app.contracts import DOMAIN_MAX_LENGTH, DOMAIN_PATTERN

_DOMAIN_RE = re.compile(DOMAIN_PATTERN)
_WWW = "www."
_LOG_TAG_LENGTH = 8
# Cheie aleasă la pornirea procesului: eticheta leagă liniile aceluiași proces,
# dar nu se poate inversa cu un dicționar de domenii (nici măcar cu listele noastre).
_LOG_KEY = secrets.token_bytes(16)


def is_valid_domain(domain: str) -> bool:
    return len(domain) <= DOMAIN_MAX_LENGTH and _DOMAIN_RE.fullmatch(domain) is not None


def verdict_key(domain: str) -> str:
    """Cheia sub care se salvează verdictul: litere mici, fără `www.` de la început."""
    name = domain.strip().lower().rstrip(".")
    if name.startswith(_WWW) and name.count(".") >= 2:
        return name[len(_WWW):]
    return name


def suffix_candidates(key: str) -> tuple[str, ...]:
    """`a.b.example.com` → (`a.b.example.com`, `b.example.com`, `example.com`), fără TLD singur.

    Potrivirea pe sufix acoperă subdomeniile din liste (ca pe telefon, shield-lists.md).
    """
    labels = key.split(".")
    return tuple(".".join(labels[index:]) for index in range(max(len(labels) - 1, 1)))


def log_tag(domain: str) -> str:
    """Eticheta scurtă din log în locul domeniului (HMAC cu cheia procesului)."""
    digest = hmac.new(_LOG_KEY, verdict_key(domain).encode("utf-8"), hashlib.sha256)
    return digest.hexdigest()[:_LOG_TAG_LENGTH]
