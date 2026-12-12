"""Pragurile și timpii maximi ai agenților (00-MASTER §3), suprascriibili din env.

Fiecare constantă se poate schimba cu `VATRA_<NUME>`, de exemplu `VATRA_WARN_FIRM=0.75`.
Tot aici stă aplicarea pragurilor: codul decide nivelul de risc, nu modelul.
"""

from __future__ import annotations

import os
from collections.abc import Iterable

from app.config import ConfigError
from app.contracts import Finding, Pattern, Risk


def _float(name: str, default: float) -> float:
    raw = os.environ.get(f"VATRA_{name}")
    if raw is None or raw.strip() == "":
        return default
    try:
        value = float(raw)
    except ValueError as exc:
        raise ConfigError(f"VATRA_{name} trebuie să fie un număr, nu {raw!r}") from exc
    if value < 0:
        raise ConfigError(f"VATRA_{name} nu poate fi negativ, nu {raw!r}")
    return value


def _choice(name: str, default: str, allowed: frozenset[str]) -> str:
    raw = (os.environ.get(f"VATRA_{name}") or default).strip().lower()
    if raw not in allowed:
        raise ConfigError(f"VATRA_{name} trebuie să fie una din {sorted(allowed)}, nu {raw!r}")
    return raw


# Praguri de încredere
WARN_SOFT = _float("WARN_SOFT", 0.5)  # de aici: avertizare blândă (risc mediu)
WARN_FIRM = _float("WARN_FIRM", 0.8)  # de aici: avertizare fermă (risc mare)
CONTENT_BLOCK = _float("CONTENT_BLOCK", 0.85)  # Conținut: domeniul intră în lista dinamică
CONTENT_WARN = _float("CONTENT_WARN", 0.5)  # Conținut: avertizare și coada de verificare

if not 0 <= WARN_SOFT < WARN_FIRM <= 1:
    raise ConfigError("Pragurile trebuie să respecte 0 ≤ VATRA_WARN_SOFT < VATRA_WARN_FIRM ≤ 1")
if not 0 <= CONTENT_WARN < CONTENT_BLOCK <= 1:
    raise ConfigError(
        "Pragurile trebuie să respecte 0 ≤ VATRA_CONTENT_WARN < VATRA_CONTENT_BLOCK ≤ 1"
    )

# Timpii maximi ai agenților, în secunde; la depășire se trece pe regula de rezervă.
TIMEOUT_TRIAGE = _float("TIMEOUT_TRIAGE", 2.0)
TIMEOUT_CALLS = _float("TIMEOUT_CALLS", 4.0)
TIMEOUT_MESSAGES = _float("TIMEOUT_MESSAGES", 4.0)
TIMEOUT_VERIFIER = _float("TIMEOUT_VERIFIER", 5.0)
TIMEOUT_JUDGE = _float("TIMEOUT_JUDGE", 3.0)
TIMEOUT_EXPLAINER = _float("TIMEOUT_EXPLAINER", 3.0)
TIMEOUT_CONTENT = _float("TIMEOUT_CONTENT", 5.0)
# Coordonatorul (zona familiei) își ia timpul din config: COORDINATOR_TIMEOUT_S.

# Bugetul lanțului pentru un mesaj verificat (F2): sub 5 secunde.
CHECK_BUDGET_S = _float("CHECK_BUDGET_S", 5.0)
# Triajul pentru MESSAGE_SHARED: „rules” (implicit, economisește un apel din buget) sau „model”.
MESSAGE_TRIAGE = _choice("MESSAGE_TRIAGE", "rules", frozenset({"rules", "model"}))
# Verificatorul: „direct” (implicit) cheamă uneltele din cod, în câteva milisecunde; „model” le dă
# modelului (3–4 s cu claude-haiku-5-5), iar Judecătorul și Explicatorul rămân atunci fără timp în
# bugetul de 5 s. Numărul și linkul vin oricum din unelte (precizarea 10 din plan).
VERIFIER_MODE = _choice("VERIFIER_MODE", "direct", frozenset({"direct", "model"}))

# Apelul în timp real (F1, WP-B2): bugetul lanțului pe un segment (ținta din specificație:
# sub 6 s; restul din cele 15 s rămâne pentru captură, rețea și transcriere) și triajul
# pentru CALL_SEGMENT, „rules” (implicit) sau „model”.
CALL_BUDGET_S = _float("CALL_BUDGET_S", 6.0)
CALL_TRIAGE = _choice("CALL_TRIAGE", "rules", frozenset({"rules", "model"}))

# Durate
MEMORY_TTL_S = _float("MEMORY_TTL_S", 600.0)  # memoria incidentului: 10 minute fără activitate
AI_VERDICT_DAYS = _float("AI_VERDICT_DAYS", 30.0)  # cât ține un verdict AI al scutului

_RISK_ORDER: dict[Risk, int] = {Risk.NONE: 0, Risk.MEDIUM: 1, Risk.HIGH: 2}
DISTINCT_PATTERNS_HIGH = 2  # atâtea tipare diferite peste WARN_SOFT dau risc mare


def risk_rank(risk: Risk) -> int:
    return _RISK_ORDER[risk]


def risk_from_confidence(confidence: float) -> Risk:
    if confidence >= WARN_FIRM:
        return Risk.HIGH
    if confidence >= WARN_SOFT:
        return Risk.MEDIUM
    return Risk.NONE


def counted(findings: Iterable[Finding]) -> list[Finding]:
    """Constatările care contează pentru prag: primite, cu un tipar real.

    Cele cu direcția „sent” (spuse de om) se păstrează pentru Judecător, dar singure
    nu pornesc o avertizare.
    """
    return [f for f in findings if f.direction == "received" and f.pattern != Pattern.NONE]


def risk_from_findings(findings: Iterable[Finding]) -> Risk:
    """Regula de rezervă a Judecătorului și baza pragurilor.

    Riscul vine din cea mai mare `confidence`; două tipare diferite peste WARN_SOFT
    înseamnă risc mare (avertizare fermă).
    """
    relevant = counted(findings)
    if not relevant:
        return Risk.NONE
    strong = {f.pattern for f in relevant if f.confidence >= WARN_SOFT}
    if len(strong) >= DISTINCT_PATTERNS_HIGH:
        return Risk.HIGH
    return risk_from_confidence(max(f.confidence for f in relevant))


def combine_risk(
    base: Risk, judged: Risk, *, distinct_patterns: int, external_evidence: bool
) -> Risk:
    """Codul aplică pragurile peste avizul Judecătorului.

    - fără constatări peste prag (base = none) nu există risc, orice ar spune modelul;
    - Judecătorul poate urca la „high” doar cu dovezi externe (număr raportat, link periculos);
    - Judecătorul poate coborî un „high” la „medium” doar pentru un singur tipar și fără
      dovezi externe; o avertizare nu dispare niciodată de tot prin model.
    """
    if base == Risk.NONE:
        return Risk.NONE
    if judged == Risk.HIGH and external_evidence:
        return Risk.HIGH
    softening = risk_rank(judged) < risk_rank(base)
    if base == Risk.HIGH and softening and distinct_patterns == 1 and not external_evidence:
        return Risk.MEDIUM
    return base
