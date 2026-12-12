"""Pașii folosiți de amândouă sondele agentului: cererea, jurnalul, verificarea zilnică și istoricul de probă."""

from __future__ import annotations

from datetime import timedelta
from typing import Any
from uuid import uuid4

from sqlalchemy import update

from app.db import Member, session_scope, utcnow
from app.db_kids import KidEvent, KidSettings
from app.kids.agent import daily
from seed.kids_probe import Caller


def ask(device: Caller, target: str, kind: str = "VIDEO") -> dict[str, Any]:
    return device.ask("POST", "me/kid/requests", {"kind": kind, "target": target})


def actions(parent: Caller, kid_id: str) -> list[dict[str, Any]]:
    return parent.ask("GET", f"kids/{kid_id}/agent/actions")["items"]


def action_on(parent: Caller, kid_id: str, target: str) -> dict[str, Any]:
    return next(item for item in actions(parent, kid_id) if item["item"] and item["item"]["target"] == target)


def run_daily(kid_id: str, days: int = 1) -> int | None:
    """Verificarea zilnică, peste `days` zile."""
    with session_scope() as db:
        return daily.run(db, db.get(Member, kid_id), utcnow() + timedelta(days=days))


def watch(kid_id: str, days: range, minutes: int, **fields: Any) -> None:
    now = utcnow().replace(hour=12)
    with session_scope() as db:
        db.add_all(
            KidEvent(
                kid_id=kid_id, event_id=uuid4().hex, kind="WATCH", at=now + timedelta(days=day), seconds=minutes * 60,
                **fields,
            )
            for day in days
        )


def set_kid(kid_id: str, **values: Any) -> None:
    with session_scope() as db:
        db.execute(update(KidSettings).where(KidSettings.kid_id == kid_id).values(**values))
