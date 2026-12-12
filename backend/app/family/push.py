"""Notificările „s-a schimbat ceva în familie”: un rând FAMILY_PUSH în outbox pe om, în tranzacția cererii.

Payload-ul are doar id-ul destinatarului și felul. Textul e generic, fără nume (worker/fcm.py).
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import datetime
from enum import StrEnum

from sqlalchemy.orm import Session

from app.db import Outbox, OutboxKind, OutboxStatus, new_id
from app.family.availability_store import quiet_push_times


class FamilyPush(StrEnum):
    """`data.kind` din FCM. Cele cu „KID_” deschid „Copiii mei” pe telefon."""

    FAMILY_JOINED = "FAMILY_JOINED"    # cineva a acceptat o invitație
    FAMILY_LEFT = "FAMILY_LEFT"        # cineva a ieșit sau a fost scos
    FAMILY_ROLE = "FAMILY_ROLE"        # un „bunic” a primit rolul de „adult”
    KID_OFFER = "KID_OFFER"            # cineva îmi propune să fiu tutore
    KID_GUARDIANS = "KID_GUARDIANS"    # s-au schimbat tutorii unui copil
    KID_GONE = "KID_GONE"              # zona unui copil a fost ștearsă


def notify_members(db: Session, member_ids: Iterable[str], kind: FamilyPush, now: datetime) -> None:
    """Niciuna nu e urgentă: așteaptă sfârșitul orelor de liniște."""
    recipients = tuple(member_ids)
    later = quiet_push_times(db, recipients, now)
    for member_id in recipients:
        db.add(
            Outbox(
                id=new_id("obx"),
                kind=OutboxKind.FAMILY_PUSH.value,
                payload={"member_id": member_id, "kind": kind.value},
                status=OutboxStatus.PENDING.value,
                attempts=0,
                run_after=later.get(member_id, now),
                created_at=now,
            )
        )
