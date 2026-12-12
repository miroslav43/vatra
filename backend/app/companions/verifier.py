"""Agentul Verificator: caută dovezi în afara mesajului, cu unelte locale.

Uneltele lucrează peste `seed/dnsc/*.json` (date de demo) și pe analiza locală a
linkurilor din `rules.py`; nu ies în rețea. Dovezile nu se ghicesc: după răspunsul
modelului, numărul raportat și riscul linkului se confirmă în cod cu aceleași unelte.
"""

from __future__ import annotations

import json
import logging
from functools import lru_cache
from pathlib import Path
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, ValidationError

from app.companions import rules, thresholds
from app.contracts import Finding, Pattern
from app.llm import ToolSpec, run_tool_agent

logger = logging.getLogger("vatra.verifier")

BACKEND_DIR = Path(__file__).resolve().parents[2]
DNSC_DIR = BACKEND_DIR / "seed" / "dnsc"
_MAX_MATCHES = 3

LinkRisk = Literal["none", "low", "medium", "high"]
_LINK_ORDER: dict[str, int] = {"none": 0, "low": 1, "medium": 2, "high": 3}


# ------------------------------------------------------------- datele de demo


class DnscAlert(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str
    titlu: str
    tipar: Pattern
    rezumat: str
    exemple_numere: list[str]
    exemple_linkuri: list[str]
    sursa: str
    adresa: str


class ReportedNumber(BaseModel):
    model_config = ConfigDict(extra="forbid")
    numar: str
    categorie: Pattern
    rapoarte: int
    observatie: str


def _load(name: str, key: str, model: type[BaseModel]) -> tuple[Any, ...]:
    path = DNSC_DIR / name
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
        return tuple(model.model_validate(item) for item in raw[key])
    except (OSError, ValueError, KeyError, TypeError, ValidationError) as exc:
        logger.warning("seed file unusable file=%s error=%s", name, type(exc).__name__)
        return ()


@lru_cache(maxsize=1)
def alerts() -> tuple[DnscAlert, ...]:
    return _load("alerts.json", "alerte", DnscAlert)


@lru_cache(maxsize=1)
def reported_numbers() -> dict[str, ReportedNumber]:
    return {rules.normalize_number(n.numar): n for n in _load("numbers.json", "numere", ReportedNumber)}


@lru_cache(maxsize=1)
def _known_bad_hosts() -> frozenset[str]:
    return frozenset(rules.link_host(link) for a in alerts() for link in a.exemple_linkuri)


# ---------------------------------------------------------------- uneltele


class LookupNumberIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    number: str


class AnalyzeLinkIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    url: str


class SearchAlertsIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    query: str


def lookup_number(args: LookupNumberIn) -> dict[str, Any]:
    normalized = rules.normalize_number(args.number)
    hit = reported_numbers().get(normalized)
    return {
        "number": normalized,
        "reported": hit is not None,
        "category": hit.categorie.value if hit else None,
        "reports": hit.rapoarte if hit else 0,
        "source": "lista numerelor raportate (date de demo)",
    }


def analyze_link(args: AnalyzeLinkIn) -> dict[str, Any]:
    assessment = rules.assess_link(args.url)
    if assessment.domain and assessment.domain in _known_bad_hosts():
        return {"domain": assessment.domain, "risk": "high",
                "reasons": [*assessment.reasons, "apare într-o alertă DNSC"]}
    return {"domain": assessment.domain, "risk": assessment.risk, "reasons": list(assessment.reasons)}


def _alert_out(alert: DnscAlert) -> dict[str, str]:
    return {"source": alert.sursa, "title": alert.titlu, "address": alert.adresa,
            "pattern": alert.tipar.value, "summary": alert.rezumat}


def search_dnsc_alerts(args: SearchAlertsIn) -> list[dict[str, str]]:
    query = rules.fold(args.query).strip()
    if query in {p.value for p in Pattern}:
        hits = [a for a in alerts() if a.tipar.value == query]
    else:
        words = {w for w in query.split() if len(w) >= 4}
        scored = [(sum(w in rules.fold(f"{a.titlu} {a.rezumat}") for w in words), a) for a in alerts()]
        hits = [a for score, a in sorted(scored, key=lambda s: -s[0]) if score > 0]
    return [_alert_out(a) for a in hits[:_MAX_MATCHES]]


TOOLS: list[ToolSpec] = [
    ToolSpec("lookup_number", "Caută un număr de telefon în lista numerelor raportate ca fraudă.",
             LookupNumberIn, lookup_number),
    ToolSpec("analyze_link", "Analizează un link (domeniu, terminație, imitații de bănci și firme) "
             "și îl caută în alertele DNSC.", AnalyzeLinkIn, analyze_link),
    ToolSpec("search_dnsc_alerts", "Caută în alertele DNSC după un tipar (de ex. safe_account) "
             "sau după cuvinte-cheie.", SearchAlertsIn, search_dnsc_alerts),
]


# ----------------------------------------------------------------- agentul


class AlertMatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    source: str
    title: str
    address: str


class VerifierReport(BaseModel):
    model_config = ConfigDict(extra="forbid")
    matches: list[AlertMatch]
    number_known: bool
    link_risk: LinkRisk


EMPTY_REPORT = VerifierReport(matches=[], number_known=False, link_risk="none")

SYSTEM = """Ești agentul Verificator al aplicației Vatra, care protejează oameni vârstnici de înșelătorii.
Primești numerele de telefon, linkurile și tiparele găsite într-un mesaj sau într-un apel.
Folosește uneltele: lookup_number pentru fiecare număr, analyze_link pentru fiecare link,
search_dnsc_alerts pentru tiparele găsite. Nu inventa rezultate: raportează doar ce întorc uneltele.
Răspunsul final:
- "matches": alertele DNSC relevante, cu "source", "title" și "address" exact ca în unealtă;
- "number_known": true doar dacă lookup_number a întors "reported": true pentru un număr;
- "link_risk": cel mai mare risc întors de analyze_link ("none" dacă nu există linkuri)."""


def _material(text: str, sender: str | None) -> tuple[list[str], list[str]]:
    numbers = rules.extract_numbers(f"{sender}\n{text}" if sender else text)
    return numbers, rules.extract_links(text)


def _direct_report(numbers: list[str], links: list[str], patterns: list[Pattern]) -> VerifierReport:
    """Rezerva (și primul tăiat): uneltele chemate direct din cod, fără model."""
    number_known = any(lookup_number(LookupNumberIn(number=n))["reported"] for n in numbers)
    risks = [analyze_link(AnalyzeLinkIn(url=link))["risk"] for link in links]
    link_risk = max(risks, key=_LINK_ORDER.__getitem__, default="none")
    found = [m for p in patterns for m in search_dnsc_alerts(SearchAlertsIn(query=p.value))]
    unique = {m["title"]: m for m in found}.values()
    matches = [AlertMatch(source=m["source"], title=m["title"], address=m["address"]) for m in unique]
    return VerifierReport(matches=matches[:_MAX_MATCHES], number_known=number_known, link_risk=link_risk)


def _confirmed(report: VerifierReport, truth: VerifierReport) -> VerifierReport:
    """Numărul și linkul vin din unelte; alertele modelului trebuie să existe în seed."""
    titles = {a.titlu for a in alerts()}
    matches = [m for m in report.matches if m.title in titles] or truth.matches
    return VerifierReport(matches=matches[:_MAX_MATCHES], number_known=truth.number_known,
                          link_risk=truth.link_risk)


async def verify(
    text: str, sender: str | None, findings: list[Finding], *, timeout_s: float | None = None
) -> VerifierReport:
    """Dovezi externe pentru numerele, linkurile și tiparele dintr-un mesaj."""
    numbers, links = _material(text, sender)
    patterns = rules.ordered([f.pattern for f in findings])
    if not (numbers or links or patterns):
        return EMPTY_REPORT
    truth = _direct_report(numbers, links, patterns)
    if thresholds.VERIFIER_MODE == "direct":
        return truth
    data = (
        f"Numere: {', '.join(numbers) or 'niciunul'}\n"
        f"Linkuri: {', '.join(links) or 'niciunul'}\n"
        f"Tipare găsite: {', '.join(p.value for p in patterns) or 'niciunul'}"
    )
    outcome = await run_tool_agent(
        "verifier", SYSTEM, data, TOOLS, VerifierReport,
        thresholds.TIMEOUT_VERIFIER if timeout_s is None else timeout_s,
        lambda: truth,
    )
    return outcome.value if outcome.used_fallback else _confirmed(outcome.value, truth)


def external_evidence(report: VerifierReport) -> bool:
    return report.number_known or report.link_risk == "high"


def findings_from_report(report: VerifierReport, text: str, sender: str | None) -> list[Finding]:
    """Dovezile externe devin constatări, cu evidence = numărul sau linkul exact din text."""
    numbers, links = _material(text, sender)
    found: list[Finding] = []
    if report.number_known:
        for raw in numbers:
            hit = reported_numbers().get(rules.normalize_number(raw))
            if hit is not None:
                found.append(rules.make_finding("verifier", hit.categorie, 0.85, raw))
    if report.link_risk == "high":
        for link in links:
            if analyze_link(AnalyzeLinkIn(url=link))["risk"] == "high":
                found.append(rules.make_finding("verifier", Pattern.PHISHING_LINK, 0.9, link))
    return found
