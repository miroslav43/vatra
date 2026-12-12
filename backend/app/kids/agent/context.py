"""Ce știe judecătorul despre copil: profilul scris de părinte, cel făcut de AI și ultimele decizii ale părinților.

Fără nume și fără istoricul căutărilor. Totul pleacă la model ca DATE, în mesajul omului.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts_agent import Avoid, ParentProfile
from app.contracts_kids import KidProfileContent, Trait
from app.db_agent import KidParentProfile
from app.db_kids import KidApproval, KidProfile, YoutubeItem

MAX_DECISIONS = 25

AVOID_LABELS: dict[Avoid, str] = {
    Avoid.VIOLENCE: "violență",
    Avoid.HORROR: "groază",
    Avoid.SWEARING: "limbaj urât",
    Avoid.PRANKS: "farse și provocări periculoase",
    Avoid.SPENDING: "reclame și cumpărături în joc",
    Avoid.ROMANCE: "relații și conținut romantic",
    Avoid.CONSPIRACY: "teorii ale conspirației",
    Avoid.STRANGERS: "discuții cu necunoscuți",
}
TRAIT_LABELS: dict[Trait, str] = {
    Trait.CURIOSITY: "curiozitate",
    Trait.CREATIVITY: "creativitate",
    Trait.SOCIAL: "sociabilitate",
    Trait.ROUTINE: "nevoie de rutină",
    Trait.PATIENCE: "răbdare",
    Trait.SELF_CONTROL: "autocontrol la ecran",
}
# Doar când părintele nu a scris vârsta: cât de mare e, de obicei, un copil la treapta aceasta.
_AGE_HINT = {1: "necunoscută, probabil 4-8 ani", 2: "necunoscută, probabil 8-12 ani", 3: "necunoscută, probabil 13-16 ani"}


@dataclass(frozen=True)
class KidContext:
    parent: ParentProfile
    data: dict[str, Any]       # gata de trimis la model


def parent_row(db: Session, kid_id: str) -> KidParentProfile | None:
    return db.scalar(
        select(KidParentProfile).where(KidParentProfile.kid_id == kid_id).execution_options(populate_existing=True)
    )


def latest_profile(db: Session, kid_id: str) -> KidProfile | None:
    return db.scalar(
        select(KidProfile)
        .where(KidProfile.kid_id == kid_id)
        .order_by(KidProfile.week_start.desc())
        .limit(1)
        .execution_options(populate_existing=True)
    )


def build(db: Session, kid_id: str, tier: int) -> KidContext | None:
    """None dacă părintele nu și-a scris profilul."""
    row = parent_row(db, kid_id)
    if row is None:
        return None
    parent = ParentProfile.model_validate(row.content)
    data: dict[str, Any] = {"varsta": parent.age or _AGE_HINT[tier], "scris_de_parinte": parent_data(parent)}
    observed = latest_profile(db, kid_id)
    if observed is not None:
        data["observat_din_comportament"] = observed_data(KidProfileContent.model_validate(observed.content))
    if decisions := _human_decisions(db, kid_id):
        data["decizii_ale_parintilor"] = decisions
    return KidContext(parent, data)


def parent_data(parent: ParentProfile) -> dict[str, Any]:
    data: dict[str, Any] = {
        "ii_place": parent.likes.strip(),
        "de_incurajat": parent.encourage.strip(),
        "de_evitat": [AVOID_LABELS[item] for item in parent.avoid],
        "de_evitat_si": parent.avoid_more.strip(),
        "il_sperie_sau_supara": parent.sensitive.strip(),
        "altceva": parent.notes.strip(),
        "trasaturi_1_putin_5_mult": {TRAIT_LABELS[trait]: level for trait, level in parent.traits.items()},
    }
    return {key: value for key, value in data.items() if value}


def observed_data(content: KidProfileContent) -> dict[str, Any]:
    data: dict[str, Any] = {
        "rezumat": content.summary,
        "interese": [note.text for note in content.interests],
        "portret": [note.text for note in content.portrait],
        "trasaturi_1_putin_5_mult": {
            TRAIT_LABELS[note.trait]: note.level for note in content.traits if note.level is not None
        },
    }
    return {key: value for key, value in data.items() if value}


def _human_decisions(db: Session, kid_id: str) -> list[dict[str, str]]:
    """Ultimele decizii luate de tutori, cu titlul din cache: cel mai bun exemplu de ce înseamnă „potrivit” la ei."""
    rows = db.execute(
        select(KidApproval.kind, KidApproval.target, KidApproval.decision, YoutubeItem.title, YoutubeItem.channel_title)
        .outerjoin(
            YoutubeItem, (YoutubeItem.youtube_id == KidApproval.target) & (YoutubeItem.kind == KidApproval.kind)
        )
        .where(KidApproval.kid_id == kid_id, KidApproval.decided_by.is_not(None))
        .order_by(KidApproval.updated_at.desc())
        .limit(MAX_DECISIONS)
    )
    words = {"ALLOW": "permis", "DENY": "oprit"}
    found: list[dict[str, str]] = []
    for kind, target, decision, title, channel in rows:
        name = target if kind == "SITE" else (title if kids_settings.title_analysis else None)
        if name:
            found.append({"ce": name, "canal": channel or "", "decizie": words.get(decision, "")})
    return found
