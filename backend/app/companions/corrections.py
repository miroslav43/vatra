"""Corecția omului în timpul apelului: „Îl cunosc, nu e fraudă” (ARCHITECTURE, „Modelul de date”).

O corecție anulează constatările legate de replicile de până atunci, nu un text anume. Fiecare
replică are un număr de ordine dat de sesiune (contor monoton, păstrat în memorie lângă replică),
iar la corecție sesiunea notează `corrected_before` = câte replici primise până atunci. Fereastra
de 6 replici și span-ul regulilor le-ar recalcula la analiza următoare, deci:
- regulile rulează pe fiecare replică în parte (`rule_hits`), deci știu replica fiecărei dovezi;
  se păstrează doar dovezile din replici cu număr ≥ `corrected_before`;
- o constatare a modelului (fără replică) se anulează doar dacă citatul apare într-o replică de
  dinainte de corecție și în NICIUNA de după, din fereastra analizată.
Replicile de după corecție se evaluează normal, chiar dacă repetă exact aceeași frază, iar un
citat corectat nu acoperă alte dovezi (fără potriviri pe subșir). Fără stare, fără I/O.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence

from app.companions import rules
from app.companions.evidence import evidence_in_text
from app.contracts import Finding

Numbered = tuple[int, tuple[str, str]]  # (număr de ordine, (vorbitor, text))
Hit = tuple[int, Finding]  # (numărul replicii din care vine dovada, constatarea)


def numbered(seqs: Sequence[int], segments: Sequence[tuple[str, str]]) -> list[Numbered]:
    return list(zip(seqs, segments))


def rule_hits(segments: Sequence[Numbered]) -> list[Hit]:
    """Regulile pe fiecare replică (context: toate replicile date), cu numărul replicii.

    Ca `rules.detect_segments`, dar fără să păstreze doar cea mai bună dovadă pe tipar: alegerea
    se face după filtrul corecției (`call_logic.merge_by_pattern`), ca o dovadă corectată să nu
    ascundă una nouă pentru același tipar.
    """
    context = "\n".join(text for _, (_, text) in segments)
    return [
        (seq, finding)
        for seq, (speaker, text) in segments
        for finding in rules.detect(
            text, context=context, direction="sent" if speaker == "elder" else "received"
        )
    ]


def quoted_hits(hits: Iterable[Hit], text: str) -> list[Hit]:
    """Doar dovezile al căror citat apare exact în `text` (ca `evidence.filter_findings`)."""
    return [(seq, finding) for seq, finding in hits if evidence_in_text(finding.evidence, text)]


def after_correction(hits: Iterable[Hit], corrected_before: int) -> list[Finding]:
    """Constatările din replicile primite după ultima corecție (fără corecție: toate)."""
    return [finding for seq, finding in hits if seq >= corrected_before]


def predates_correction(finding: Finding, window: Sequence[Numbered], corrected_before: int) -> bool:
    """Pentru constatările modelului: citatul e doar în replici de dinainte de corecție."""
    if corrected_before <= 0:
        return False
    before = any(seq < corrected_before and evidence_in_text(finding.evidence, text)
                 for seq, (_, text) in window)
    after = any(seq >= corrected_before and evidence_in_text(finding.evidence, text)
                for seq, (_, text) in window)
    return before and not after


def drop_predating(
    findings: Iterable[Finding], window: Sequence[Numbered], corrected_before: int
) -> list[Finding]:
    return [f for f in findings if not predates_correction(f, window, corrected_before)]
