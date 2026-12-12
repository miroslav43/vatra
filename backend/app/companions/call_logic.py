"""Funcțiile pure ale apelului în timp real (F1), folosite de `call_session.CallSession`.

Situația din catalog pentru cererea de ajutor, unirea constatărilor pe tipar (regulile sunt
prag minim), tiparele care contează pentru mesaj, regula aplicației bancare și adunarea
dovezilor externe pe tot apelul. Fără stare, fără I/O.
"""

from __future__ import annotations

from app.companions import rules, thresholds
from app.companions.verifier import VerifierReport
from app.contracts import Finding, Pattern, Risk, Situation

_MAX_MATCHES = 3
_LINK_ORDER: dict[str, int] = {"none": 0, "low": 1, "medium": 2, "high": 3}

_BANK_FRAUD = frozenset({
    Pattern.BANK_IMPERSONATION, Pattern.SAFE_ACCOUNT, Pattern.CODE_REQUEST, Pattern.REMOTE_ACCESS,
})
_IMPERSONATION = frozenset({Pattern.RELATIVE_IN_TROUBLE, Pattern.CHANGED_NUMBER})


def situation_for(patterns: list[Pattern]) -> Situation:
    """Situația din catalog pentru cererea de ajutor, după tiparul cel mai grav."""
    for pattern in rules.ordered(patterns):
        if pattern in _BANK_FRAUD:
            return Situation.POSSIBLE_BANK_FRAUD
        if pattern in _IMPERSONATION:
            return Situation.POSSIBLE_IMPERSONATION
    return Situation.URGENT


def merge_by_pattern(findings: list[Finding]) -> list[Finding]:
    """Regulile sunt prag minim: pentru același (tipar, direcție) rămâne încrederea maximă."""
    best: dict[tuple[Pattern, str], Finding] = {}
    for finding in findings:
        key = (finding.pattern, finding.direction)
        if key not in best or finding.confidence > best[key].confidence:
            best[key] = finding
    return list(best.values())


def strong_patterns(findings: list[Finding]) -> list[Pattern]:
    """Tiparele primite peste WARN_SOFT, în ordinea priorității pentru mesaj."""
    return rules.ordered([
        f.pattern for f in thresholds.counted(findings) if f.confidence >= thresholds.WARN_SOFT
    ])


def context_risk(base: Risk, banking_open: bool) -> Risk:
    """Regula aplicației bancare: un tipar (risc mediu) + aplicația bancară → risc mare."""
    if banking_open and base == Risk.MEDIUM:
        return Risk.HIGH
    return base


def merge_reports(old: VerifierReport, new: VerifierReport) -> VerifierReport:
    """Dovezile externe se adună pe tot apelul (un număr raportat rămâne raportat)."""
    matches = list({m.title: m for m in [*old.matches, *new.matches]}.values())[:_MAX_MATCHES]
    link_risk = max(old.link_risk, new.link_risk, key=_LINK_ORDER.__getitem__)
    return VerifierReport(
        matches=matches, number_known=old.number_known or new.number_known, link_risk=link_risk
    )


# „Vă sun de la bancă” spus singur: un apel obișnuit de la bancă începe la fel. Avertizarea vine abia
# cu o cerere (cod, bani, cont sigur, acces la telefon), cu aplicația bancară deschisă sau cu dovezi
# externe (număr raportat, link periculos). Se aplică pe toate constatările primite, și pe cele sub prag,
# și chiar la risc mare: acolo cererea de ajutor pleacă automat, deci o alarmă falsă ar fi cea mai gravă.
IDENTITY_ONLY: frozenset[Pattern] = frozenset({Pattern.BANK_IMPERSONATION})


def identity_claim_only(patterns: list[Pattern], banking_open: bool, external: bool) -> bool:
    return bool(patterns) and set(patterns) <= IDENTITY_ONLY and not banking_open and not external
