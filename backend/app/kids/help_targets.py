"""Țintele în care modelul a recunoscut un copil care cere ajutor (`agent/judge.py`, HELP).

Regulile din `danger.py` prind titlurile știute; restul le recunoaște doar modelul, la „Cer voie”. De atunci ținta se
poartă la fel ca una prinsă de reguli: nu intră în istoric, nu ajunge la un tutore și iese și din ce era deja salvat,
fiindcă browserul trimite „oprit” înainte ca un copil să poată cere voie. Nimic de aici nu se loghează.
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import date

from sqlalchemy import delete, select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.auth import hash_token
from app.contracts_kids import KidEventKind, TargetKind
from app.db_agent import HelpTarget
from app.db_kids import KidEvent

Key = tuple[TargetKind, str]


def _hash(key: Key) -> str:
    return hash_token(f"help-target:{key[0].value}:{key[1]}")


def known(db: Session, keys: Iterable[Key]) -> set[Key]:
    hashes = {_hash(key): key for key in keys}
    if not hashes:
        return set()
    found = db.scalars(select(HelpTarget.target_hash).where(HelpTarget.target_hash.in_(hashes)))
    return {hashes[item] for item in found}


def forget(db: Session, keys: Iterable[Key]) -> None:
    """Doar pentru sonde: țintele lor de probă nu rămân în bază."""
    db.execute(delete(HelpTarget).where(HelpTarget.target_hash.in_([_hash(key) for key in keys])))


def remember(db: Session, kind: TargetKind, target: str, today: date) -> None:
    """Ține minte ținta și o scoate din istoric, la orice copil. Minutele văzute rămân, fără video. Nu face commit."""
    db.execute(insert(HelpTarget).values(target_hash=_hash((kind, target)), created_on=today).on_conflict_do_nothing())
    if kind is TargetKind.SITE:
        db.execute(delete(KidEvent).where(KidEvent.domain == target))
        return
    column = KidEvent.video_id if kind is TargetKind.VIDEO else KidEvent.channel_id
    db.execute(delete(KidEvent).where(column == target, KidEvent.kind == KidEventKind.BLOCKED.value))
    db.execute(update(KidEvent).where(column == target).values(video_id=None, channel_id=None))
