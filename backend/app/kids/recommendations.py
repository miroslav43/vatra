"""Canale YouTube propuse părintelui, din lista fixă `recommendations.json`, potrivite pe teme și treaptă.

Lista e aleasă de echipă; ID-urile au fost verificate pe feed-ul public al fiecărui canal. Nu spunem că un
canal e „sigur”: părintele se uită și aprobă. Ce e deja aprobat sau blocat nu se mai propune.
"""

from __future__ import annotations

import json
from collections.abc import Sequence
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_kids import ChannelSuggestion, ItemOut, KidTopic, TargetKind
from app.db_kids import KidApproval, YoutubeItem

MAX_SUGGESTIONS = 4
MAX_PER_TOPIC = 2
_FILE = Path(__file__).with_name("recommendations.json")


@dataclass(frozen=True)
class Channel:
    channel_id: str
    title: str
    topic: KidTopic
    tiers: tuple[int, ...]
    why: str


@lru_cache(maxsize=1)
def channels() -> tuple[Channel, ...]:
    rows = json.loads(_FILE.read_text(encoding="utf-8"))
    return tuple(
        Channel(row["channel_id"], row["title"], KidTopic(row["topic"]), tuple(row["tiers"]), row["why"])
        for row in rows
    )


def suggest(db: Session, kid_id: str, tier: int, topics: Sequence[KidTopic]) -> list[ChannelSuggestion]:
    """Cel mult 4 canale: întâi pe temele copilului, apoi câte unul din alte teme, ca noutate."""
    decided = set(
        db.scalars(
            select(KidApproval.target).where(
                KidApproval.kid_id == kid_id, KidApproval.kind == TargetKind.CHANNEL.value
            )
        )
    )
    free = [c for c in channels() if tier in c.tiers and c.channel_id not in decided]
    chosen: list[Channel] = []
    for topic in topics:
        chosen += [c for c in free if c.topic is topic][:MAX_PER_TOPIC]
    seen = {c.topic for c in chosen}
    for channel in free:
        if channel.topic not in seen:
            seen.add(channel.topic)
            chosen.append(channel)
    chosen = chosen[:MAX_SUGGESTIONS]
    images = _images(db, [c.channel_id for c in chosen])
    return [
        ChannelSuggestion(
            item=ItemOut(
                kind=TargetKind.CHANNEL,
                target=c.channel_id,
                title=c.title,
                channel_id=c.channel_id,
                channel_title=c.title,
                image_url=images.get(c.channel_id),
            ),
            topic=c.topic,
            why=c.why,
        )
        for c in chosen
    ]


def _images(db: Session, channel_ids: list[str]) -> dict[str, str | None]:
    """Doar ce e deja în cache: cererea profilului nu așteaptă după YouTube."""
    rows = db.execute(
        select(YoutubeItem.youtube_id, YoutubeItem.image_url).where(
            YoutubeItem.kind == TargetKind.CHANNEL.value, YoutubeItem.youtube_id.in_(channel_ids)
        )
    ).all()
    return {youtube_id: image for youtube_id, image in rows}
