"""Vatra Coordonator, varianta pe reguli (ARCHITECTURE, „Contractele agenților”).

Coordonatorul alege doar dintre candidații dați de reguli (legătură activă, consimțământ
valid), deci nu poate trimite cererea altcuiva. Varianta pe reguli este și rezerva
variantei cu model: primul candidat, după prioritate.

Interfața `choose_helper(candidates) -> str` rămâne aceeași pentru o variantă cu model,
care ar primi aceiași candidați și ar putea întoarce doar unul dintre ei (validat aici).
Modelul NU se cheamă acum.
"""

from __future__ import annotations

from collections.abc import Sequence


def choose_helper(candidates: Sequence[str]) -> str:
    """Primul candidat; `candidates` vine deja ordonat după prioritatea legăturii."""
    if not candidates:
        raise ValueError("Coordonatorul are nevoie de cel puțin un candidat.")
    return candidates[0]


def validate_choice(candidates: Sequence[str], chosen: str | None) -> str:
    """Pentru varianta cu model: o alegere din afara listei se înlocuiește cu regula."""
    if chosen is not None and chosen in candidates:
        return chosen
    return choose_helper(candidates)
