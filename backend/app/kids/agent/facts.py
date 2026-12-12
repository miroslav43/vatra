"""Ce e, de fapt, ținta cerută: titlul și descrierea de pe YouTube sau din Google Play, ori prima pagină a site-ului.

Tot ce se adună aici e scris de altcineva, deci ajunge la model doar ca DATE. Regulile care nu au nevoie de AI se
hotărăsc tot aici: limita de 18 ani pusă de YouTube sau de PEGI și site-urile oprite pentru toți copiii. În bază ajung
doar datele publice.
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
from app.kids import danger, help_targets, youtube
from app.kids import youtube_api as api
from app.kids.phone import apps, catalog
from app.kids.youtube import YoutubeError
from app.shield.classify import classify
from app.shield.fetch import PageSnapshot, fetch_page

log = logging.getLogger("vatra.kids.agent")

_DESCRIPTION_MAX = 700
_PAGE_TEXT_MAX = 1200
_MAX_TAGS = 12
_MAX_UPLOADS = 15


# Aici oricine își face pagini sau fișiere, pe subdomenii ori pe adrese proprii: prima pagină nu spune nimic despre ele,
# iar un site permis le deschide pe toate. „Da” îl spune doar un părinte.
_OPEN_HOSTS = frozenset({
    "blogspot.com", "wordpress.com", "github.io", "gitlab.io", "netlify.app", "vercel.app", "pages.dev", "web.app",
    "firebaseapp.com", "herokuapp.com", "glitch.me", "repl.co", "replit.app", "wixsite.com", "weebly.com", "webnode.ro",
    "webnode.com", "jimdofree.com", "carrd.co", "tumblr.com", "neocities.org", "itch.io", "fandom.com", "substack.com",
    "medium.com", "google.com", "google.ro", "bing.com", "yahoo.com", "duckduckgo.com", "archive.org", "t.me",
    "dropbox.com", "mega.nz", "mediafire.com", "imgur.com", "reddit.com", "discord.com", "vk.com",
})


@dataclass(frozen=True)
class TargetFacts:
    """`data` pentru model. `stop` = oprit fără AI; `cry_for_help` = nu are voie să ajungă la un tutore.

    `ask_only`: modelul o citește (poate e un strigăt de ajutor sau ceva de oprit), dar un „da” rămâne al părintelui.
    """

    data: dict[str, Any] | None = None
    channel_id: str | None = None
    stop: str | None = None
    cry_for_help: bool = False
    ask_only: bool = False


NOTHING = TargetFacts()


def asks_for_help(
    db: Session, kid_id: str, kind: TargetKind, target: str, now: datetime
) -> tuple[bool, set[help_targets.Key]]:
    """Fără model: ținta spune că un copil caută ajutor, deci cererea nu pleacă la un tutore.

    La fel dacă modelul a recunoscut-o deja la acest copil, pe ea sau pe canalul ei. Întoarce și cheile verificate, ca
    cererea să fie recitită după blocare prin aceleași chei.
    """
    item = youtube.items_out(db, [(kind, target)], now, kid_id)[kind, target]
    keys = {(kind, target)} | ({(TargetKind.CHANNEL, item.channel_id)} if item.channel_id else set())
    if kind is TargetKind.SITE:
        helps = danger.is_help_site(target)
    elif kind is TargetKind.APP:
        helps = apps.is_private(db, kid_id, target) or apps.is_help_app(target, item.title)
    else:
        helps = danger.hides_title(item.title)
    return helps or bool(help_targets.known(db, kid_id, keys)), keys


def collect(db: Session, kind: TargetKind, target: str, now: datetime, watched: list[str] | None = None) -> TargetFacts:
    """Fără fapte de ajuns (`data` gol) agentul nu hotărăște. Nu ține tranzacția deschisă cât așteaptă rețeaua."""
    if kind is TargetKind.SITE:
        return _site(target)
    if kind is TargetKind.APP:
        return _app(db, target, now)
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
    # Fără detalii, limita de vârstă se vede doar din cache: `embeddable` e fals și la un video de la 18 ani.
    return TargetFacts(data=data, channel_id=found.channel_id, ask_only=more is None and found.embeddable is not True)


def _channel(db: Session, channel_id: str, now: datetime, watched: list[str]) -> TargetFacts:
    """Un canal permis înseamnă și video-urile viitoare: fără ultimele lui titluri nu se hotărăște."""
    key = (TargetKind.CHANNEL, channel_id)
    found = youtube.known(db, [key], now).get(key)
    db.commit()
    if found is None or not found.title:
        return NOTHING
    try:
        uploads, adult = _uploads(channel_id)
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
    return TargetFacts(data=data, channel_id=channel_id, ask_only=adult)


def _uploads(channel_id: str) -> tuple[list[str], bool]:
    """Ultimele titluri, și ale celor care nu pot porni în aplicație, și dacă vreunul e (sau ar putea fi) de la 18 ani."""
    if not api.has_key():
        _, videos = api.feed(channel_id)
        return [video.title for video in videos][:_MAX_UPLOADS], True      # feed-ul nu spune vârsta
    ids = api.api_uploads(channel_id)[:_MAX_UPLOADS]
    found = api.api_videos(ids)
    videos = [found[video_id] for video_id in ids if video_id in found]
    unsure = len(videos) < len(ids) or any(video.age_limited for video in videos)
    return [video.title for video in videos], unsure


def _app(db: Session, package: str, now: datetime) -> TargetFacts:
    """Doar pagina publică. Ce face copilul în aplicație și cât stă în ea nu se judecă aici."""
    info = catalog.info(db, package, now)
    db.commit()
    if info is None or not info.found:
        return NOTHING
    if apps.is_help_app(package, info.title or ""):
        return TargetFacts(cry_for_help=True)
    if info.pegi == catalog.ADULT_PEGI:
        return TargetFacts(stop="În Google Play e marcată PEGI 18, doar pentru adulți.")
    return TargetFacts(
        data={
            "fel": "aplicație de telefon",
            "nume": info.title,
            "dezvoltator": info.developer or "necunoscut",
            "categorie": info.genre or "necunoscută",
            "varsta_pegi": info.pegi or "necunoscută",
            "cumparaturi_in_aplicatie": info.purchases,
            "reclame": info.ads,
            "descriere": info.description or "",
        }
    )


def _site(domain: str) -> TargetFacts:
    """Scutul hotărăște întâi; abia apoi se citește prima pagină. Ambele sunt async, deci rulează pe bucla serverului."""
    try:
        action, page = from_thread.run(_read_site, domain)
    except Exception as exc:  # noqa: BLE001 - un site care nu se poate citi ajunge la părinte
        log.info("kids.agent_site_unreadable type=%s", type(exc).__name__)
        return NOTHING
    if action is ShieldAction.BLOCK:
        return TargetFacts(stop="E un site pentru adulți sau cu jocuri pe bani.")
    if page is None or not (page.title or page.description or page.text):
        return NOTHING
    open_host = any(domain == host or domain.endswith(f".{host}") for host in _OPEN_HOSTS)
    return TargetFacts(
        data={
            "fel": "site",
            "adresa": domain,
            "titlu": page.title,
            "descriere": page.description[:_DESCRIPTION_MAX],
            "text": page.text[:_PAGE_TEXT_MAX],
        },
        ask_only=open_host or action is not ShieldAction.ALLOW,
    )


async def _read_site(domain: str) -> tuple[ShieldAction, PageSnapshot | None]:
    verdict = await classify(domain)
    page = await fetch_page(domain) if verdict.action is not ShieldAction.BLOCK else None
    return verdict.action, page
