"""Corecția omului în timpul apelului: „Îl cunosc, nu e fraudă” (ARCHITECTURE, „Modelul de date”).

O corecție anulează constatările de până acum ale apelului. Fereastra de 6 replici și span-ul
regulilor le-ar recalcula la următoarea analiză, deci sesiunea ține un set de dovezi corectate,
(tipar, citat normalizat), și le filtrează. Citatul se normalizează cu `rules.fold` (fără
diacritice, litere mici, spații comprimate); același tipar cu un citat care îl cuprinde pe cel
corectat (sau invers, de cel puțin MIN_OVERLAP_CHARS caractere) contează tot ca aceeași dovadă,
fiindcă modelul poate cita aceeași replică puțin diferit de la o analiză la alta. O dovadă nouă,
diferită, trece și poate avertiza din nou. Fără stare, fără I/O; nimic de aici nu se loghează.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence

from app.companions import rules
from app.contracts import Finding, Pattern

CorrectionKey = tuple[Pattern, str]

MIN_OVERLAP_CHARS = 8  # sub atât, doar potrivirea exactă (un citat scurt nu acoperă alte dovezi)


def correction_key(finding: Finding) -> CorrectionKey:
    return finding.pattern, rules.fold(finding.evidence)


def keys_of(findings: Iterable[Finding]) -> frozenset[CorrectionKey]:
    return frozenset(correction_key(finding) for finding in findings)


def rule_keys(segments: Sequence[tuple[str, str]]) -> frozenset[CorrectionKey]:
    """Toate dovezile găsite de reguli în replicile date, nu doar cea mai bună pe tipar.

    Așa, o dovadă mai slabă din aceleași replici nu reapare ca „nouă” când cea mai bună iese
    din fereastra de 6.
    """
    context = "\n".join(text for _, text in segments)
    return frozenset(
        correction_key(finding)
        for speaker, text in segments
        for finding in rules.detect(
            text, context=context, direction="sent" if speaker == "elder" else "received"
        )
    )


def is_corrected(finding: Finding, corrected: frozenset[CorrectionKey]) -> bool:
    pattern, quoted = correction_key(finding)
    if not quoted:
        return False
    for corrected_pattern, corrected_quote in corrected:
        if corrected_pattern != pattern:
            continue
        if quoted == corrected_quote:
            return True
        shorter, longer = sorted((quoted, corrected_quote), key=len)
        if len(shorter) >= MIN_OVERLAP_CHARS and shorter in longer:
            return True
    return False


def uncorrected(findings: Iterable[Finding], corrected: frozenset[CorrectionKey]) -> list[Finding]:
    """Constatările care nu repetă o dovadă corectată (fără corecții: toate, neschimbate)."""
    items = list(findings)
    if not corrected:
        return items
    return [finding for finding in items if not is_corrected(finding, corrected)]
