"""Ce permite și ce blochează un tutore: video-uri, canale, site-uri și aplicații, cu tema aleasă de el.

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
from app.db_kids import KidApproval, KidRequest, KidSettings
from app.family import errors
from app.kids import youtube
from app.kids.access import KidAccess
from app.kids.agent import channels, ledger
from app.kids.phone import apps

log = logging.getLogger(__name__)

_NOT_FOUND = "Nu am găsit această decizie. Poate a fost deja ștearsă."
_PROTECTED = (
    "Aplicația aceasta ține de telefon și nu se poate opri: copilul are nevoie de ea ca să sune, să scrie sau să "
    "folosească telefonul."
)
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
    by_agent = ledger.active_targets(db, rows[0].kid_id) if rows else set()
    kid_id = rows[0].kid_id if rows else None
    items = youtube.items_out(db, [(TargetKind(row.kind), row.target) for row in rows], now, kid_id)
    return [
        ApprovalOut(
            id=row.id,
            item=items[TargetKind(row.kind), row.target],
            decision=Decision(row.decision),
            topic=KidTopic(row.topic) if row.topic else None,
            updated_at=row.updated_at,
            by_agent=(row.kind, row.target) in by_agent,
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
    """Upsert pe (copil, fel, țintă), pentru o țintă deja normalizată. O decizie a agentului se înlocuiește.

    422 la oprirea unei aplicații fără de care telefonul nu mai e telefon.
    """
    if kind is TargetKind.APP and decision is Decision.DENY and apps.is_protected(target):
        raise errors.invalid(_PROTECTED)
    # Pe rând cu agentul (act.decide): altfel ar putea permite un video de pe canalul oprit chiar acum.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == access.kid.id).with_for_update())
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
    ledger.human_decided(db, access.kid.id, kind, target, access.caller.id, now)
    if kind is TargetKind.CHANNEL and decision is Decision.DENY:
        channels.close_videos(db, access.kid.id, target, now, access.caller.id)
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


def remove(db: Session, access: KidAccess, approval_id: str, now: datetime) -> None:
    """Scoate decizia: de acum hotărăște treapta. Agentul nu o pune la loc, oricare din ei ar fi luat-o."""
    removed = db.execute(
        delete(KidApproval)
        .where(KidApproval.id == approval_id, KidApproval.kid_id == access.kid.id)
        .returning(KidApproval.kind, KidApproval.target)
    ).one_or_none()
    if removed is None:
        raise errors.not_found(_NOT_FOUND)
    kind, caller = TargetKind(removed.kind), access.caller.id
    if not ledger.human_decided(db, access.kid.id, kind, removed.target, caller, now, state=ledger.UNDONE):
        ledger.hands_off(db, access.kid.id, kind, removed.target, caller, now)
    log.info("kids.approval_removed approval_id=%s kid_id=%s", approval_id, access.kid.id)
