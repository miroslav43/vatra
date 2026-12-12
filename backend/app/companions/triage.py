"""Agentul Triaj: decide ce specialiști pornesc pentru un eveniment."""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict

from app.companions import rules, thresholds
from app.contracts import EventType
from app.llm import run_agent

Specialist = Literal["calls", "messages", "verifier"]

_FOR_EVENT: dict[EventType, tuple[Specialist, ...]] = {
    EventType.CALL_STARTED: ("calls", "verifier"),
    EventType.CALL_SEGMENT: ("calls", "verifier"),
    EventType.APP_FOREGROUND: ("calls",),
    EventType.MESSAGE_SHARED: ("messages", "verifier"),
}
_SUMMARY_CHARS = 1500  # Triajul primește un rezumat scurt, nu tot textul

SYSTEM = """Ești agentul Triaj al aplicației Vatra, care protejează oameni vârstnici de înșelătorii.
Primești tipul unui eveniment de pe telefon (o replică dintr-un apel, un mesaj trimis la verificat)
și un fragment din el. Alegi ce specialiști pornesc:
- "calls": analizează replicile unui apel telefonic;
- "messages": analizează un mesaj (SMS, WhatsApp) trimis la verificat;
- "verifier": caută dovezi externe când apar numere de telefon, linkuri sau tipare cunoscute
  de înșelătorie (bancă, cont sigur, coduri, rude la necaz, curier, premii).
Pentru un eveniment banal întorci o listă goală. Când ai dubii, pornești specialistul:
o verificare în plus costă puțin, o înșelătorie scăpată costă mult.
În "reason" scrii o propoziție scurtă, în română, fără să citezi textul."""


class TriageOutput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    specialists: list[Specialist]
    reason: str


def allowed_for(event_type: EventType) -> tuple[Specialist, ...]:
    return _FOR_EVENT.get(event_type, ())


def triage_rules(event_type: EventType, text: str, sender: str | None = None) -> list[str]:
    """Triaj pe reguli (fără model), folosit pentru MESSAGE_SHARED când bugetul e strâns.

    Specialistul principal pornește mereu (omul a cerut verificarea); Verificatorul
    pornește doar dacă are ce verifica: linkuri, numere sau un tipar găsit de reguli.
    """
    allowed = allowed_for(event_type)
    if not allowed:
        return []
    probe = f"{sender}\n{text}" if sender else text
    has_material = bool(
        rules.extract_links(probe) or rules.extract_numbers(probe) or rules.detect(text)
    )
    return [s for s in allowed if s != "verifier" or has_material]


def _fallback_all(event_type: EventType) -> TriageOutput:
    """Rezerva din contract: pornesc toți specialiștii tipului de eveniment."""
    return TriageOutput(specialists=list(allowed_for(event_type)), reason="regula de rezervă")


async def triage(
    event_type: EventType, text: str, *, timeout_s: float | None = None
) -> list[str]:
    """Specialiștii de pornit, din "calls", "messages", "verifier" (doar cei permiși)."""
    allowed = allowed_for(event_type)
    if not allowed or not text.strip():
        return []
    data = f"Tipul evenimentului: {event_type.value}\nFragment:\n{text[:_SUMMARY_CHARS]}"
    outcome = await run_agent(
        "triage",
        SYSTEM,
        data,
        TriageOutput,
        thresholds.TIMEOUT_TRIAGE if timeout_s is None else timeout_s,
        lambda: _fallback_all(event_type),
        max_tokens=256,
    )
    chosen = set(outcome.value.specialists)
    return [s for s in allowed if s in chosen]
