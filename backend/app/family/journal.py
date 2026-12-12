"""Jurnalul de transparență (principiul 10, regula 8 a porții).

Fiecare decizie a porții, permisă sau respinsă, intră în jurnalul titularului: destinatarul,
numele câmpurilor trimise, versiunea consimțământului, decizia și motivul. Niciodată valori.
"""

from __future__ import annotations

from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session, aliased

from app.contracts import GateDecision, JournalEntryOut, SignalType
from app.db import JournalEntry, Member, new_id

JOURNAL_LIMIT = 200


def add_entries(
    db: Session,
    *,
    owner_id: str,
    signal_id: str | None,
    signal_type: SignalType,
    recipients: Sequence[str | None],
    fields: Sequence[str],
    grant_version: int | None,
    decision: GateDecision,
    reason: str | None,
    now: datetime,
) -> None:
    """O intrare pe destinatar; `recipients=(None,)` pentru o respingere fără destinatar cunoscut."""
    for recipient_id in recipients or (None,):
        db.add(
            JournalEntry(
                id=new_id("jrn"),
                owner_id=owner_id,
                signal_id=signal_id,
                signal_type=signal_type.value,
                recipient_id=recipient_id,
                fields=list(fields),
                grant_version=grant_version,
                decision=decision.value,
                reason=reason,
                created_at=now,
            )
        )


def list_entries(db: Session, owner_id: str, limit: int = JOURNAL_LIMIT) -> list[JournalEntryOut]:
    """Jurnalul titularului, cele mai noi intrări primele."""
    recipient = aliased(Member)
    rows = db.execute(
        select(JournalEntry, recipient.display_name)
        .outerjoin(recipient, recipient.id == JournalEntry.recipient_id)
        .where(JournalEntry.owner_id == owner_id)
        .order_by(JournalEntry.created_at.desc(), JournalEntry.id.desc())
        .limit(limit)
    )
    return [
        JournalEntryOut(
            id=entry.id,
            signal_type=SignalType(entry.signal_type),
            recipient_name=name,
            fields=list(entry.fields or []),
            grant_version=entry.grant_version,
            decision=GateDecision(entry.decision),
            reason=entry.reason,
            created_at=entry.created_at,
        )
        for entry, name in rows
    ]
