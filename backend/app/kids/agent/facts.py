"""Ce e, de fapt, ținta cerută: titlul, canalul și descrierea de pe YouTube, sau prima pagină a site-ului.

Tot ce se adună aici e scris de altcineva, deci ajunge la model doar ca DATE. Regulile care nu au nevoie de AI se
hotărăsc tot aici: limita de vârstă pusă de YouTube și site-urile oprite pentru toți copiii. Nimic nu se salvează.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from anyio import from_thread
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts import ShieldAction
from app.contracts_kids import TargetKind
from app.kids import danger, youtube
from app.kids.youtube import YoutubeError
from app.shield.classify import classify
from app.shield.fetch import PageSnapshot, fetch_page

log = logging.getLogger("vatra.kids.agent")

_DESCRIPTION_MAX = 700
_PAGE_TEXT_MAX = 1200
_MAX_TAGS = 12
_MAX_UPLOADS = 15


@dataclass(frozen=True)
class TargetFacts:
    """`data` pentru model. `stop` = oprit fără AI; `cry_for_help` = nu are voie să ajungă la un tutore."""

    data: dict[str, Any] | None = None
    channel_id: str | None = None
    stop: str | None = None
    cry_for_help: bool = False


NOTHING = TargetFacts()


def asks_for_help(db: Session, kind: TargetKind, target: str, now: datetime) -> bool:
    """Doar regulile, fără model: ținta spune că un copil caută ajutor, deci cererea nu pleacă la un tutore."""
    if kind is TargetKind.SITE:
        return danger.is_help_site(target)
    return danger.hides_title(youtube.items_out(db, [(kind, target)], now)[kind, target].title)


def collect(db: Session, kind: TargetKind, target: str, now: datetime, watched: list[str] | None = None) -> TargetFacts:
    """Fără fapte de ajuns (`data` gol) agentul nu hotărăște. Nu ține tranzacția deschisă cât așteaptă rețeaua."""
    if kind is TargetKind.SITE:
        return _site(target)
    if not kids_settings.title_analysis:
        return NOTHING
    if kind is TargetKind.VIDEO:
        return _video(db, target, now)
    return _channel(db, target, now, watched or [])


def _video(db: Session, video_id: str, now: datetime) -> TargetFacts:
    key = (TargetKind.VIDEO, video_id)
    found = youtube.known(db, [key], now).get(key)
    db.commit()
    if found is None or not found.title:
        return NOTHING
    if danger.hides_title(found.title):
        return TargetFacts(channel_id=found.channel_id, cry_for_help=True)
    more = youtube.details(TargetKind.VIDEO, video_id)
    if more is not None and more.age_limited:
        return TargetFacts(channel_id=found.channel_id, stop="YouTube îl permite doar de la 18 ani.")
    data: dict[str, Any] = {
        "fel": "video YouTube",
        "titlu": found.title,
        "canal": found.channel_title or "necunoscut",
        "durata_minute": round(found.duration_s / 60) if found.duration_s else None,
        "marcat_pentru_copii": found.made_for_kids,
    }
    if more is not None:
        data |= {"descriere": more.description[:_DESCRIPTION_MAX], "etichete": list(more.tags[:_MAX_TAGS])}
    return TargetFacts(data=data, channel_id=found.channel_id)


def _channel(db: Session, channel_id: str, now: datetime, watched: list[str]) -> TargetFacts:
    """Un canal permis înseamnă și video-urile viitoare: fără ultimele lui titluri nu se hotărăște."""
    key = (TargetKind.CHANNEL, channel_id)
    found = youtube.known(db, [key], now).get(key)
    db.commit()
    if found is None or not found.title:
        return NOTHING
    try:
        uploads = [item.title for item in youtube.channel_videos(db, channel_id, now)[:_MAX_UPLOADS]]
        db.commit()
    except YoutubeError:
        return NOTHING
    if not uploads:
        return NOTHING
    more = youtube.details(TargetKind.CHANNEL, channel_id)
    data: dict[str, Any] = {"fel": "canal YouTube", "nume": found.title, "ultimele_video_uri": uploads}
    if watched:
        data["vazute_de_copil"] = watched
    if more is not None:
        data["descriere"] = more.description[:_DESCRIPTION_MAX]
    return TargetFacts(data=data, channel_id=channel_id)


def _site(domain: str) -> TargetFacts:
    """Scutul hotărăște întâi; abia apoi se citește prima pagină. Ambele sunt async, deci rulează pe bucla serverului."""
    try:
        action, page = from_thread.run(_read_site, domain)
    except Exception as exc:  # noqa: BLE001 - un site care nu se poate citi ajunge la părinte
        log.info("kids.agent_site_unreadable type=%s", type(exc).__name__)
        return NOTHING
    if action is ShieldAction.BLOCK:
        return TargetFacts(stop="E un site pentru adulți sau cu jocuri pe bani.")
    if action is not ShieldAction.ALLOW or page is None or not (page.title or page.description or page.text):
        return NOTHING
    return TargetFacts(
        data={
            "fel": "site",
            "adresa": domain,
            "titlu": page.title,
            "descriere": page.description[:_DESCRIPTION_MAX],
            "text": page.text[:_PAGE_TEXT_MAX],
        }
    )


async def _read_site(domain: str) -> tuple[ShieldAction, PageSnapshot | None]:
    verdict = await classify(domain)
    page = await fetch_page(domain) if verdict.action is ShieldAction.ALLOW else None
    return verdict.action, page
