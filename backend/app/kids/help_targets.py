"""Țintele în care modelul a recunoscut un copil care cere ajutor (`agent/judge.py`, HELP).

Regulile din `danger.py` prind titlurile știute; restul le recunoaște doar modelul, la „Cer voie”. De atunci ținta se
poartă la fel ca una prinsă de reguli: nu intră în istoric, nu ajunge la un tutore și iese și din ce era deja salvat,
fiindcă browserul trimite „oprit” înainte ca un copil să poată cere voie. Nimic de aici nu se loghează.

Contează doar pentru copilul care a cerut: modelul citește și ce a scris părintele lui, deci ce hotărăște pentru o
familie nu are voie să ascundă ceva din istoricul alteia. Copilul intră doar în amprentă, nu într-o coloană.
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


def _hash(kid_id: str, key: Key) -> str:
    return hash_token(f"help-target:{kid_id}:{key[0].value}:{key[1]}")


def known(db: Session, kid_id: str, keys: Iterable[Key]) -> set[Key]:
    hashes = {_hash(kid_id, key): key for key in keys}
    if not hashes:
        return set()
    found = db.scalars(select(HelpTarget.target_hash).where(HelpTarget.target_hash.in_(hashes)))
    return {hashes[item] for item in found}


def remember(db: Session, kid_id: str, kind: TargetKind, target: str, today: date) -> None:
    """Ține minte ținta și o scoate din istoricul copilului. Minutele văzute rămân, fără video. Nu face commit."""
    row = {"target_hash": _hash(kid_id, (kind, target)), "created_on": today}
    db.execute(insert(HelpTarget).values(row).on_conflict_do_nothing())
    mine = KidEvent.kid_id == kid_id
    if kind is TargetKind.SITE:
        db.execute(delete(KidEvent).where(mine, KidEvent.domain == target))
        return
    column = KidEvent.video_id if kind is TargetKind.VIDEO else KidEvent.channel_id
    db.execute(delete(KidEvent).where(mine, column == target, KidEvent.kind == KidEventKind.BLOCKED.value))
    db.execute(update(KidEvent).where(mine, column == target).values(video_id=None, channel_id=None))
