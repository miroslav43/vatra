"""Notificările către tutori: un rând KID_PUSH în outbox pe tutore, în tranzacția cererii.

Payload-ul are doar id-uri și felul notificării. Textul e generic, fără numele copilului (worker/fcm.py).
"""

from __future__ import annotations

from collections.abc import Collection
from datetime import datetime
from enum import StrEnum

from sqlalchemy import delete
from sqlalchemy.orm import Session

from app.db import Outbox, OutboxKind, OutboxStatus, new_id
from app.family.availability_store import quiet_push_times
from app.kids.access import guardian_ids


class KidPush(StrEnum):
    """`data.kind` din FCM; telefonul deschide „Copiii mei” pentru toate."""

    KID_REQUEST = "KID_REQUEST"    # „Cineva din familie îți cere voie”
    KID_ALERT = "KID_ALERT"        # pleacă imediat, și în orele de liniște
    KID_REMOVED = "KID_REMOVED"    # un dispozitiv a fost scos sau a ieșit din cont
    KID_TIER = "KID_TIER"          # o propunere de treaptă așteaptă răspuns
    KID_DEVICE = "KID_DEVICE"      # copilul a intrat cu contul lui pe un dispozitiv nou
    KID_AGENT = "KID_AGENT"        # ce a hotărât agentul, cel mult una pe zi, seara
    KID_THEMES = "KID_THEMES"      # profilul săptămânii: temele grele au crescut mult (doar cine a cerut-o)


def notify_guardians(
    db: Session, kid_id: str, kind: KidPush, now: datetime, *, skip: str | None = None,
    only: Collection[str] | None = None,
) -> int:
    """Câte o notificare pentru fiecare tutore, în afară de `skip` (cel care tocmai a făcut schimbarea) și, cu
    `only`, doar pentru tutorii de acolo (notificarea temelor grele, pe care o cere fiecare pentru el).

    Cele neurgente așteaptă sfârșitul orelor de liniște.
    """
    guardians = tuple(
        guardian for guardian in guardian_ids(db, kid_id) if guardian != skip and (only is None or guardian in only)
    )
    later = {} if kind is KidPush.KID_ALERT else quiet_push_times(db, guardians, now)
    for guardian_id in guardians:
        db.add(
            Outbox(
                id=new_id("obx"),
                kind=OutboxKind.KID_PUSH.value,
                payload={"kid_id": kid_id, "guardian_id": guardian_id, "kind": kind.value},
                status=OutboxStatus.PENDING.value,
                attempts=0,
                run_after=later.get(guardian_id, now),
                created_at=now,
            )
        )
    return len(guardians)


def forget_pushes(db: Session, kid_id: str) -> None:
    """La ștergere: și un rând deja trimis spune că un anumit copil a avut o alertă."""
    db.execute(
        delete(Outbox).where(Outbox.kind == OutboxKind.KID_PUSH.value, Outbox.payload["kid_id"].astext == kid_id)
    )
