"""Ce permite și ce blochează un tutore: video-uri, canale și site-uri, cu tema aleasă de el.

O singură decizie pe țintă: una nouă o înlocuiește pe cea veche și închide cererea deschisă a copilului
pe aceeași țintă. Ordinea blocării e mereu decizia, apoi cererea. Țintele nu intră în log.
"""

from __future__ import annotations

import logging
from collections.abc import Iterable
from datetime import datetime

from sqlalchemy import delete, select, update
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.contracts_kids import ApprovalCreate, ApprovalOut, Decision, KidRequestState, KidTopic, TargetKind
from app.db import new_id
from app.db_kids import KidApproval, KidRequest
from app.family import errors
from app.kids import youtube
from app.kids.access import KidAccess

log = logging.getLogger(__name__)

_NOT_FOUND = "Nu am găsit această decizie. Poate a fost deja ștearsă."
ANSWER_STATE: dict[Decision, KidRequestState] = {
    Decision.ALLOW: KidRequestState.APPROVED,
    Decision.DENY: KidRequestState.DENIED,
}


def list_approvals(db: Session, kid_id: str, now: datetime) -> list[ApprovalOut]:
    """Toate deciziile, cele mai noi întâi."""
    rows = db.scalars(
        select(KidApproval)
        .where(KidApproval.kid_id == kid_id)
        .order_by(KidApproval.updated_at.desc(), KidApproval.id)
    )
    return approvals_out(db, rows, now)


def approvals_out(db: Session, rows: Iterable[KidApproval], now: datetime) -> list[ApprovalOut]:
    rows = list(rows)
    items = youtube.items_out(db, [(TargetKind(row.kind), row.target) for row in rows], now)
    return [
        ApprovalOut(
            id=row.id,
            item=items[TargetKind(row.kind), row.target],
            decision=Decision(row.decision),
            topic=KidTopic(row.topic) if row.topic else None,
            updated_at=row.updated_at,
        )
        for row in rows
    ]


def approve(db: Session, access: KidAccess, body: ApprovalCreate, now: datetime) -> KidApproval:
    """Adaugă sau înlocuiește decizia; `target` poate fi un link, un ID sau un domeniu."""
    target = youtube.normalize_target(body.kind, body.target)
    row = save(db, access, body.kind, target, body.decision, body.topic, now)
    close_open(db, access, body.kind, target, body.decision, now)
    return row


def save(
    db: Session,
    access: KidAccess,
    kind: TargetKind,
    target: str,
    decision: Decision,
    topic: KidTopic | None,
    now: datetime,
) -> KidApproval:
    """Upsert pe (copil, fel, țintă), pentru o țintă deja normalizată."""
    changes = {
        "decision": decision.value,
        "topic": topic.value if topic else None,
        "decided_by": access.caller.id,
        "updated_at": now,
    }
    row = db.scalars(
        insert(KidApproval)
        .values(id=new_id("kap"), kid_id=access.kid.id, kind=kind.value, target=target, **changes)
        .on_conflict_do_update(constraint="uq_kid_approvals_target", set_=changes)
        .returning(KidApproval),
        execution_options={"populate_existing": True},
    ).one()
    log.info(
        "kids.approval_saved approval_id=%s kid_id=%s by=%s", row.id, access.kid.id, access.caller.id
    )
    return row


def close_open(
    db: Session, access: KidAccess, kind: TargetKind, target: str, decision: Decision, now: datetime
) -> bool:
    """Închide cererea OPEN pe țintă, cu același răspuns. False dacă nu era niciuna."""
    result = db.execute(
        update(KidRequest)
        .where(
            KidRequest.kid_id == access.kid.id,
            KidRequest.kind == kind.value,
            KidRequest.target == target,
            KidRequest.state == KidRequestState.OPEN.value,
        )
        .values(state=ANSWER_STATE[decision].value, answered_at=now, answered_by=access.caller.id)
    )
    return bool(result.rowcount)


def remove(db: Session, access: KidAccess, approval_id: str) -> None:
    """Scoate decizia: de acum hotărăște treapta."""
    result = db.execute(
        delete(KidApproval).where(KidApproval.id == approval_id, KidApproval.kid_id == access.kid.id)
    )
    if not result.rowcount:
        raise errors.not_found(_NOT_FOUND)
    log.info("kids.approval_removed approval_id=%s kid_id=%s", approval_id, access.kid.id)
