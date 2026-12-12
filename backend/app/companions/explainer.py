"""Agentul Explicator: scrie mesajul pe înțelesul omului (titlu de cel mult 12 cuvinte).

Primește doar riscul și tiparele (niciun text venit din afară), deci nu poate fi păcălit
de mesajul analizat. Rezerva: mesajele fixe din `rules.py`.
"""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict, field_validator

from app.companions import rules, thresholds
from app.contracts import Pattern, Risk
from app.llm import run_agent

HEADLINE_MAX_WORDS = 12

Audience = Literal["elder", "helper"]

SYSTEM = """Ești agentul Explicator al aplicației Vatra. Scrii mesajul pe care îl vede pe ecran
un om vârstnic (sau omul lui de sprijin) când Vatra a observat o posibilă înșelătorie.
Primești nivelul de risc, tiparele observate și cui îi vorbești.
- "headline": cel mult 12 cuvinte, la persoana a doua singular („tu”), spune clar ce să nu facă
  sau ce să facă acum (de exemplu „Nu da niciun cod. Sună pe cineva cunoscut.”);
- "detail": una sau două propoziții simple: ce ai observat și de ce contează;
- "button_label": 2–4 cuvinte, pasul sigur (de exemplu „Sun pe cineva cunoscut” sau „Cere ajutor”).
Reguli: fără termeni tehnici și fără engleză; nu spui niciodată că mesajul este sigur;
nu inventezi sume, nume sau detalii; nu sperii inutil: risc mediu = îndemn la verificare,
risc mare = oprește-te și cere ajutor. Pentru omul de sprijin vorbești despre „persoana ta”."""


class Explanation(BaseModel):
    model_config = ConfigDict(extra="forbid")
    headline: str
    detail: str
    button_label: str

    @field_validator("headline")
    @classmethod
    def _short_headline(cls, value: str) -> str:
        if not value.strip() or len(value.split()) > HEADLINE_MAX_WORDS:
            raise ValueError(f"titlul trebuie să aibă între 1 și {HEADLINE_MAX_WORDS} cuvinte")
        return value.strip()

    @field_validator("detail", "button_label")
    @classmethod
    def _not_empty(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("câmpul nu poate fi gol")
        return value.strip()


def fixed(risk: Risk, patterns: list[Pattern], audience: Audience = "elder") -> Explanation:
    """Rezerva: mesajele fixe din `rules.py`, după tiparul cel mai grav."""
    chosen = rules.ordered(patterns)
    if risk == Risk.NONE or not chosen:
        headline, detail, button = rules.NONE_MESSAGE
        return Explanation(headline=headline, detail=detail, button_label=button)
    observed = rules.OBSERVED_SEPARATOR.join(rules.OBSERVED_LABEL[p] for p in chosen)
    if audience == "helper":
        prefix, advice, button = rules.HELPER_MESSAGE
        return Explanation(
            headline=f"{prefix} {rules.OBSERVED_LABEL[chosen[0]]}",
            detail=f"Am observat: {observed}. {advice}", button_label=button,
        )
    headline, detail = rules.FIXED_MESSAGES[chosen[0]]
    return Explanation(
        headline=headline, detail=rules.OBSERVED_TEMPLATE.format(detail=detail, observed=observed),
        button_label=rules.BUTTON_LABEL.get(risk, rules.NONE_MESSAGE[2]),
    )


def _data(risk: Risk, patterns: list[Pattern], audience: Audience) -> str:
    chosen = rules.ordered(patterns)
    observed = ", ".join(f"{p.value} ({rules.OBSERVED_LABEL[p]})" for p in chosen)
    who = "omul protejat (bunica sau bunicul)" if audience == "elder" else "omul de sprijin"
    return f"Risc: {risk.value}\nTipare observate: {observed}\nÎi vorbești lui: {who}"


async def explain(
    risk: Risk,
    patterns: list[Pattern],
    audience: Audience = "elder",
    *,
    timeout_s: float | None = None,
) -> Explanation:
    """Mesajul pentru om; fără risc, răspunsul fix „Nu am observat nimic suspect”."""
    if risk == Risk.NONE or not rules.ordered(patterns):
        return fixed(Risk.NONE, [], audience)
    outcome = await run_agent(
        "explainer",
        SYSTEM,
        _data(risk, patterns, audience),
        Explanation,
        thresholds.TIMEOUT_EXPLAINER if timeout_s is None else timeout_s,
        lambda: fixed(risk, patterns, audience),
        max_tokens=384,
    )
    return outcome.value
