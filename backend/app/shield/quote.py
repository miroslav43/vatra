"""Verificarea citatului agentului Conținut: `evidence` trebuie să existe în ce a văzut modelul.

Ambele părți se normalizează la fel înainte de comparare: NFKC, fără caractere Unicode de format
(Cf: spații de lățime zero, cratimă moale, BOM), ghilimele și liniuțe unificate, spații
comprimate, fără diferență de majuscule. Textul în care se caută cuprinde tot ce primește modelul
(`content_agent.page_data`): domeniul, redirecționările, titlul, descrierea și textul vizibil.
Nimic de aici nu se loghează.
"""

from __future__ import annotations

import unicodedata

from app.shield.fetch import PageSnapshot

EVIDENCE_MIN_CHARS = 3  # un citat mai scurt nu dovedește nimic

_QUOTES = {ord(char): '"' for char in "\"“”„‟«»″〝〞＂"}
_APOSTROPHES = {ord(char): "'" for char in "'‘’‚‛′`´"}
_DASHES = {ord(char): "-" for char in "‐‑‒–—―−﹘﹣－"}
_TRANSLATE = {**_QUOTES, **_APOSTROPHES, **_DASHES}


def normalize_quote(text: str) -> str:
    """Forma comună a citatului și a paginii, pentru o comparare cuvânt cu cuvânt."""
    folded = unicodedata.normalize("NFKC", text)
    visible = "".join(char for char in folded if unicodedata.category(char) != "Cf")
    return " ".join(visible.translate(_TRANSLATE).split()).casefold()


def page_haystack(page: PageSnapshot) -> str:
    parts = (page.domain, page.final_domain, *page.redirects, page.title, page.description, page.text)
    return normalize_quote("\n".join(part for part in parts if part))


def evidence_in_page(evidence: str, page: PageSnapshot) -> bool:
    """Citatul apare cuvânt cu cuvânt în ce a primit modelul despre pagină."""
    quoted = normalize_quote(evidence)
    return len(quoted) >= EVIDENCE_MIN_CHARS and quoted in page_haystack(page)
