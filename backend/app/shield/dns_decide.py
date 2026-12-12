"""Decizia DNS-ului de familie pentru un nume: aceleași reguli ca scutul de pe telefon.

Funcția primește doar etichetele numelui întrebat: nu știe cine a întrebat, de pe ce token sau ce
tip de înregistrare. Nu scrie nimic în bază și nu loghează nimic.

- un verdict care blochează în `domain_verdicts` (LIST, AI peste prag, REVIEW cu categorie) pe nume
  sau pe un domeniu-părinte → BLOCK (`verdicts.find_verdict`, aceeași ordine ca la `/shield/classify`);
- nume care nu e nume de gazdă (octeți ciudați, „.” într-o etichetă) și nu e blocat → REFUSE: ce nu
  putem verifica nu trece (ca tunelul de pe telefon);
- fără niciun verdict, dar cu un nume suspect (filtrul din `names.py`) → CLASSIFY: trece acum, iar
  clasificarea pornește în fundal;
- altfel → ALLOW.
"""

from __future__ import annotations

from enum import Enum

from app.db import session_scope
from app.shield.dns_message import host_name, trailing_host_labels
from app.shield.names import is_valid_domain, suspicious_category, verdict_key
from app.shield.verdicts import StoredVerdict, find_verdict

# Sufixe care nu se trimit niciodată la clasificare (ca NEVER_CLASSIFY_SUFFIXES de pe telefon).
NEVER_CLASSIFY_SUFFIXES: tuple[str, ...] = (".arpa", ".local", ".lan", ".home", ".internal")


class DnsAction(Enum):
    BLOCK = "block"
    REFUSE = "refuse"
    CLASSIFY = "classify"
    ALLOW = "allow"


def _lookup(key: str) -> StoredVerdict | None:
    with session_scope() as db:
        return find_verdict(db, key)


def _lookup_key(labels: tuple[str, ...]) -> str | None:
    """Cheia pentru `domain_verdicts`: etichetele valide de la final, fără TLD-ul singur."""
    suffix = trailing_host_labels(labels)
    if len(suffix) < 2:
        return None
    return verdict_key(".".join(suffix))


def worth_classifying(name: str) -> bool:
    """Numele trece filtrul local și are forma cerută de `/shield/classify` (DOMAIN_PATTERN)."""
    key = verdict_key(name)
    if any(key.endswith(suffix) for suffix in NEVER_CLASSIFY_SUFFIXES):
        return False
    return is_valid_domain(key) and suspicious_category(key) is not None


def decide(labels: tuple[str, ...]) -> DnsAction:
    """Decizia pentru etichetele unei întrebări (sincron: din cod async prin run_in_threadpool)."""
    if not labels:
        return DnsAction.ALLOW  # rădăcina („.”): nu e un domeniu de blocat
    key = _lookup_key(labels)
    stored = _lookup(key) if key is not None else None
    if stored is not None and stored.blocking:
        return DnsAction.BLOCK
    name = host_name(labels)
    if name is None:
        return DnsAction.REFUSE
    if stored is None and worth_classifying(name):
        return DnsAction.CLASSIFY
    return DnsAction.ALLOW
