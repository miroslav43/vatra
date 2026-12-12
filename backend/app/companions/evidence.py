"""Filtrul de dovezi: o constatare fără citat exact din textul analizat se aruncă.

`evidence` trebuie să apară cuvânt cu cuvânt în text; singura toleranță este la spații
(spații multiple, rânduri noi). Literele mari, diacriticele și punctuația contează.
"""

from __future__ import annotations

import re
from collections.abc import Iterable

from app.contracts import Finding

_SPACES = re.compile(r"\s+")


def normalize_spaces(text: str) -> str:
    return _SPACES.sub(" ", text).strip()


def evidence_in_text(evidence: str, text: str) -> bool:
    quoted = normalize_spaces(evidence)
    return bool(quoted) and quoted in normalize_spaces(text)


def filter_findings(findings: Iterable[Finding], text: str) -> list[Finding]:
    """Păstrează doar constatările al căror `evidence` apare exact în `text`."""
    haystack = normalize_spaces(text)
    kept: list[Finding] = []
    for finding in findings:
        quoted = normalize_spaces(finding.evidence)
        if quoted and quoted in haystack:
            kept.append(finding)
    return kept
