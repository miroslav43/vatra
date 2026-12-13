"""Evenimentele de pe TV, extensie și telefon: ce intră în istoric și ce nu intră niciodată.

Filtrele, în ordine: informarea văzută, „Pauză pentru adulți”, ce poate trimite dispozitivul, vechimea,
pericolul (doar căutările), apoi „Made for Kids”. Apelantul face commit; `receive` face și el unul, înainte
de partea lentă (modelul, YouTube), ca o conexiune la bază să nu aștepte după rețea.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from datetime import datetime, timedelta, timezone
from typing import Any

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.config_kids import kids_settings
from app.contracts_kids import (
    HelpCard,
    KidAlertCategory,
    KidDeviceKind,
    KidEventIn,
    KidEventKind,
    KidEventsResponse,
    TargetKind,
)
from app.db import new_id
from app.db_kids import KidAlert, KidDevice, KidEvent, KidSettings
from app.kids import danger, help_cards, help_targets, youtube
from app.kids.access import KidAccess, guardian_ids, require_notice, still_open
from app.kids.danger import Assessment, DangerAction
from app.kids.decisions import Rules, load_rules
from app.kids.pause import is_paused
from app.kids.push import KidPush, notify_guardians
from app.kids.usage import minutes_today
from app.shield.names import is_valid_domain, verdict_key

log = logging.getLogger("vatra.kids.events")

MAX_AGE = timedelta(days=2)
MAX_AHEAD = timedelta(minutes=5)
ALERT_EVERY = timedelta(hours=12)
_KINDS = {
    KidDeviceKind.TV: frozenset({KidEventKind.WATCH, KidEventKind.SEARCH, KidEventKind.BLOCKED}),
    KidDeviceKind.BROWSER: frozenset(KidEventKind),
    KidDeviceKind.PHONE: frozenset({KidEventKind.BLOCKED}),   # telefonul are deja scutul, nu și istoric
}


def receive(
    db: Session, access: KidAccess, device: KidDevice, events: list[KidEventIn], now: datetime
) -> KidEventsResponse:
    """Salvează ce se poate salva. `accepted` = rândurile noi; un `event_id` retrimis nu se numără."""
    require_notice(access)
    kid = access.kid
    if is_paused(device, now):
        return KidEventsResponse(accepted=0, minutes_today=minutes_today(db, kid, now))
    allowed = _allowed_kinds(KidDeviceKind(device.kind))
    cleaned = [
        event.model_copy(update={"at": _aware(event.at), "query": clean_query(event.query)}) for event in events
    ]
    usable = [event for event in cleaned if event.kind in allowed and -MAX_AHEAD <= now - event.at <= MAX_AGE]
    db.commit()
    checked = danger.assess_all([event.query for event in usable if event.kind is KidEventKind.SEARCH and event.query])
    rows = _rows(db, access, device, usable, checked, now)
    db.commit()
    if not still_open(db, access):
        return KidEventsResponse(accepted=0, minutes_today=0)
    help_card = respond(db, kid.id, checked.values(), now)
    accepted = save(db, rows)
    log.info(
        "kids.events kid_id=%s device_id=%s received=%d accepted=%d", kid.id, device.device_id, len(events), accepted
    )
    return KidEventsResponse(accepted=accepted, minutes_today=minutes_today(db, kid, now), help=help_card)


def _allowed_kinds(device: KidDeviceKind) -> frozenset[KidEventKind]:
    """Telefonul trimite și căutările din Chrome, dar numai cu KIDS_CHROME_SEARCH; trec prin același filtru de pericol."""
    if device is KidDeviceKind.PHONE and kids_settings.chrome_search:
        return _KINDS[device] | {KidEventKind.SEARCH}
    return _KINDS[device]


def clean_query(query: str | None) -> str:
    """Căutarea pe un rând, fără caractere de control."""
    return " ".join("".join(char if char.isprintable() else " " for char in query or "").split())


def _aware(at: datetime) -> datetime:
    return at if at.tzinfo is not None else at.replace(tzinfo=timezone.utc)


def save(db: Session, rows: list[dict[str, Any]]) -> int:
    if not rows:
        return 0
    statement = insert(KidEvent).values(rows).on_conflict_do_nothing(constraint="uq_kid_events_client_id")
    return len(db.scalars(statement.returning(KidEvent.seq)).all())


def event_row(
    kid_id: str, device: KidDevice, event_id: str, kind: KidEventKind, at: datetime, **fields: Any
) -> dict[str, Any]:
    """Un rând cu toate coloanele, ca rândurile diferite să încapă în același INSERT."""
    empty = {"seconds": 0, "video_id": None, "channel_id": None, "query": None, "domain": None, "topic": None}
    return {
        "kid_id": kid_id, "device_id": device.device_id, "event_id": event_id, "kind": kind.value, "at": at,
        **empty, **fields,
    }


def _rows(
    db: Session,
    access: KidAccess,
    device: KidDevice,
    events: list[KidEventIn],
    checked: dict[str, Assessment],
    now: datetime,
) -> list[dict[str, Any]]:
    rules = load_rules(db, access.kid.id, access.settings.tier)
    videos = {(TargetKind.VIDEO, event.video_id) for event in events if event.video_id}
    facts = youtube.known(db, videos, now)
    domains = {(TargetKind.SITE, verdict_key(event.domain)) for event in events if event.domain}
    owners = {event.video_id: _channel_of(event, facts) for event in events if event.video_id}
    channels = {(TargetKind.CHANNEL, channel) for channel in owners.values() if channel}
    private = help_targets.known(db, access.kid.id, videos | domains | channels)
    rows: list[dict[str, Any]] = []
    for event in events:
        fields: dict[str, Any] | None = None
        if event.kind is KidEventKind.SEARCH:
            fields = search_fields(event.query, checked[event.query]) if event.query else None
        elif event.kind is KidEventKind.SITE:
            fields = _site_fields(event.domain, private)
        elif event.video_id and (event.kind is KidEventKind.BLOCKED or event.seconds > 0):
            key = (TargetKind.VIDEO, event.video_id)
            hidden = key in private or (TargetKind.CHANNEL, owners[event.video_id]) in private
            fields = _video_fields(event, facts.get(key), rules, hidden)
        elif event.kind is KidEventKind.BLOCKED:
            fields = _site_fields(event.domain, private)
        if fields is not None:
            rows.append(event_row(access.kid.id, device, event.event_id, event.kind, event.at, **fields))
    return rows


def _channel_of(event: KidEventIn, facts: dict[tuple[TargetKind, str], youtube.YtData]) -> str | None:
    found = facts.get((TargetKind.VIDEO, event.video_id or ""))
    return (found.channel_id if found else None) or event.channel_id


def search_fields(query: str, checked: Assessment) -> dict[str, Any] | None:
    """Textul intră în istoric doar dacă modelul l-a verificat; altfel rămâne doar că a fost o căutare.

    Tema grea (violență, arme…) stă în `topic` și se numără în profil; o căutare neverificată nu are temă.
    """
    if checked.action is DangerAction.SAVE:
        return {"query": query, "topic": checked.theme.value if checked.theme else None}
    return {"query": None} if checked.action is DangerAction.UNCHECKED else None


def _site_fields(raw: str | None, private: set[help_targets.Key]) -> dict[str, Any] | None:
    domain = verdict_key(raw or "")
    if not is_valid_domain(domain) or danger.is_help_site(domain) or (TargetKind.SITE, domain) in private:
        return None
    return {"domain": domain}


def _video_fields(
    event: KidEventIn, facts: youtube.YtData | None, rules: Rules, private: bool
) -> dict[str, Any] | None:
    """Un video „Made for Kids” (sau despre care nu știm) lasă în istoric doar minutele și tema.

    La fel unul al cărui titlu spune că un copil caută ajutor: altfel ce am ascuns la căutare ajunge la tutore
    prin istoric. Dacă a fost oprit, nu rămâne niciun rând.
    """
    hidden = private or (facts is not None and bool(facts.title) and danger.hides_title(facts.title))
    if hidden and event.kind is KidEventKind.BLOCKED:
        return None
    channel_id = (facts.channel_id if facts else None) or event.channel_id
    fields: dict[str, Any] = {"topic": rules.topic_for(event.video_id, channel_id)}
    if event.kind is KidEventKind.WATCH:
        fields["seconds"] = event.seconds
    if facts is not None and facts.made_for_kids is False and not hidden:
        fields |= {"video_id": event.video_id, "channel_id": channel_id}
    return fields


# ------------------------------------------------------------- ajutorul


def respond(db: Session, kid_id: str, results: Iterable[Assessment], now: datetime) -> HelpCard | None:
    """Cardul pentru copil și, doar la ALERT, vestea pentru tutori.

    O căutare despre abuz în aceeași cerere oprește și celelalte alerte: laolaltă, e aceeași îndoială.
    """
    found = list(results)
    if any(item.action is DangerAction.HELP_ONLY for item in found):
        return help_cards.family_card()
    categories = {item.category for item in found if item.action is DangerAction.ALERT}
    ordered = [category for category in KidAlertCategory if category in categories]
    if ordered:
        told = _alert(db, kid_id, ordered, now)
        return help_cards.alert_card(ordered[0], told)
    if any(item.action is DangerAction.SKIP for item in found):
        return help_cards.helpline_card()
    return None


def _alert(db: Session, kid_id: str, categories: list[KidAlertCategory], now: datetime) -> bool:
    """Câte o alertă pe categorie, cel mult una la 12 ore; False dacă nu e niciun tutore care să afle."""
    if not guardian_ids(db, kid_id):
        return False
    # Cererile aceluiași copil intră pe rând, ca două căutări simultane să nu dea două alerte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    recent = set(
        db.scalars(select(KidAlert.category).where(KidAlert.kid_id == kid_id, KidAlert.created_at > now - ALERT_EVERY))
    )
    new = [category for category in categories if category.value not in recent]
    for category in new:
        db.add(KidAlert(id=new_id("kal"), kid_id=kid_id, category=category.value, created_at=now))
    if new:
        notify_guardians(db, kid_id, KidPush.KID_ALERT, now)
        db.flush()
    return True
