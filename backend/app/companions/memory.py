"""Memoria incidentului: doar în proces, niciodată pe disc, niciodată în loguri.

Cheia este arbitrară (incident, apel, verificare). O intrare expiră la MEMORY_TTL_S
(10 minute) după ultima activitate; curățarea se face leneș, la fiecare acces.
Intrările sunt imuabile: fiecare actualizare pune o copie nouă în dicționar.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field, replace

from pydantic import BaseModel

from app.companions import thresholds
from app.contracts import Finding


@dataclass(frozen=True)
class MemoryEntry:
    # repr=False: conținutul nu ajunge niciodată într-un log sau într-un mesaj de eroare
    segments: tuple[tuple[str, str], ...] = field(default=(), repr=False)
    # numărul de ordine al fiecărei replici, aliniat cu `segments` (contorul sesiunii, monoton)
    seqs: tuple[int, ...] = ()
    findings: tuple[Finding, ...] = field(default=(), repr=False)
    response: BaseModel | None = field(default=None, repr=False)
    touched_at: float = 0.0

    def __repr__(self) -> str:
        return f"MemoryEntry(segments={len(self.segments)}, findings={len(self.findings)})"


_store: dict[str, MemoryEntry] = {}


def _now() -> float:
    return time.monotonic()


def _purge(now: float) -> None:
    expired = [key for key, entry in _store.items() if now - entry.touched_at > thresholds.MEMORY_TTL_S]
    for key in expired:
        del _store[key]


def _put(key: str, entry: MemoryEntry) -> MemoryEntry:
    _store[key] = entry
    return entry


def get(key: str) -> MemoryEntry | None:
    """Intrarea vie pentru cheie (și o reîmprospătează), sau None."""
    now = _now()
    _purge(now)
    entry = _store.get(key)
    if entry is None:
        return None
    return _put(key, replace(entry, touched_at=now))


def peek(key: str) -> MemoryEntry | None:
    """Intrarea vie pentru cheie, fără să-i prelungească viața (pentru cache-ul de verdicte)."""
    _purge(_now())
    return _store.get(key)


def append_segment(key: str, speaker: str, text: str, *, seq: int | None = None) -> MemoryEntry:
    """Adaugă o replică; `seq` (opțional) e numărul ei de ordine dat de apelant (sesiunea)."""
    now = _now()
    _purge(now)
    entry = _store.get(key, MemoryEntry())
    number = seq if seq is not None else (entry.seqs[-1] + 1 if entry.seqs else 0)
    return _put(key, replace(
        entry, segments=(*entry.segments, (speaker, text)), seqs=(*entry.seqs, number), touched_at=now
    ))


def last_segments(key: str, count: int = 6) -> list[tuple[str, str]]:
    entry = get(key)
    return list(entry.segments[-count:]) if entry else []


def add_findings(key: str, findings: list[Finding]) -> MemoryEntry:
    now = _now()
    _purge(now)
    entry = _store.get(key, MemoryEntry())
    return _put(key, replace(entry, findings=(*entry.findings, *findings), touched_at=now))


def clear_findings(key: str) -> tuple[Finding, ...]:
    """Șterge constatările intrării (corecția omului); întoarce ce s-a șters. Segmentele rămân."""
    now = _now()
    _purge(now)
    entry = _store.get(key)
    if entry is None:
        return ()
    _put(key, replace(entry, findings=(), touched_at=now))
    return entry.findings


def set_response(key: str, response: BaseModel) -> MemoryEntry:
    now = _now()
    _purge(now)
    entry = _store.get(key, MemoryEntry())
    return _put(key, replace(entry, response=response, touched_at=now))


def clear(key: str) -> bool:
    """Șterge intrarea (de ex. la închiderea incidentului). True dacă exista."""
    _purge(_now())
    return _store.pop(key, None) is not None


def size() -> int:
    """Câte intrări vii sunt; singurul lucru despre memorie care poate apărea într-un log."""
    _purge(_now())
    return len(_store)
