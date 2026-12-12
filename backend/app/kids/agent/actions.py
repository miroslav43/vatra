"""„Ce a hotărât Vatra”, pentru tutori: jurnalul, „le-am văzut” și „Întoarce”."""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app.contracts_agent import AgentActionKind, AgentActionOut, AgentActionsOut, AgentActionState
from app.contracts_kids import HISTORY_DAYS, ApprovalCreate, Decision, TargetKind
from app.db_agent import KidAgentAction
from app.db_kids import KidApproval, KidSettings
from app.family import errors
from app.kids import approvals, youtube
from app.kids.access import KidAccess
from app.kids.agent import ledger

log = logging.getLogger("vatra.kids.agent")

MAX_ITEMS = 100
_SHOWN = [state.value for state in AgentActionState]
_NOT_FOUND = "Nu am găsit această decizie."
_CLOSED = "Decizia aceasta s-a schimbat deja. Uită-te la valoarea de acum în setările copilului."


def list_actions(db: Session, kid_id: str, now: datetime) -> AgentActionsOut:
    rows = list(
        db.scalars(
            select(KidAgentAction)
            .where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.state.in_(_SHOWN),
                KidAgentAction.reason.is_not(None),
                KidAgentAction.created_at > now - timedelta(days=HISTORY_DAYS),
            )
            .order_by(KidAgentAction.created_at.desc(), KidAgentAction.id)
            .limit(MAX_ITEMS)
        )
    )
    items = youtube.items_out(db, [_target(row) for row in rows if row.target], now, kid_id)
    return AgentActionsOut(
        items=[
            AgentActionOut(
                id=row.id,
                kind=AgentActionKind(row.kind),
                item=items[_target(row)] if row.target else None,
                from_value=(row.old or {}).get("value"),
                to_value=(row.new or {}).get("value"),
                reason=row.reason or "",
                state=AgentActionState(row.state),
                can_undo=row.state == ledger.ACTIVE,
                seen=row.seen_at is not None,
                created_at=row.created_at,
            )
            for row in rows
        ]
    )


def mark_seen(db: Session, kid_id: str, now: datetime) -> None:
    db.execute(
        update(KidAgentAction)
        .where(KidAgentAction.kid_id == kid_id, KidAgentAction.seen_at.is_(None))
        .values(seen_at=now)
    )


def undo(db: Session, access: KidAccess, action_id: str, now: datetime) -> None:
    """404 dacă nu e a copilului, 409 dacă nu mai e în vigoare.

    Un refuz întors devine „Da”-ul tutorelui: altfel, la treptele 1 și 2, ținta ar rămâne tot închisă. Ce a permis sau a
    adăugat agentul iese din listă. Minutele și treapta revin la valoarea veche.
    """
    kid_id = access.kid.id
    row = db.get(KidAgentAction, action_id)
    if row is None or row.kid_id != kid_id or row.state not in _SHOWN or row.reason is None:
        raise errors.not_found(_NOT_FOUND)
    if row.target:
        _undo_target(db, access, row, now)
    else:
        _undo_value(db, access, row, now)
    log.info("kids.agent_undone action_id=%s kid_id=%s by=%s", action_id, kid_id, access.caller.id)


def _undo_target(db: Session, access: KidAccess, row: KidAgentAction, now: datetime) -> None:
    """Setările, decizia, apoi jurnalul: aceeași ordine de blocare ca la orice decizie."""
    kid_id, (kind, target) = access.kid.id, _target(row)
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    approval = db.scalar(
        select(KidApproval)
        .where(KidApproval.kid_id == kid_id, KidApproval.kind == kind.value, KidApproval.target == target)
        .with_for_update()
    )
    db.refresh(row)
    if row.state != ledger.ACTIVE or approval is None:
        raise errors.conflict(_CLOSED)
    denied = approval.decision == Decision.DENY.value
    ledger.human_decided(db, kid_id, kind, target, access.caller.id, now, state=ledger.UNDONE)
    if denied:
        approvals.approve(db, access, ApprovalCreate(kind=kind, target=target, decision=Decision.ALLOW), now)
    else:
        db.execute(delete(KidApproval).where(KidApproval.id == approval.id))


def _undo_value(db: Session, access: KidAccess, row: KidAgentAction, now: datetime) -> None:
    settings = db.scalar(
        select(KidSettings)
        .where(KidSettings.kid_id == access.kid.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    db.refresh(row)
    if settings is None or row.state != ledger.ACTIVE:
        raise errors.conflict(_CLOSED)
    field = "tier" if row.kind == AgentActionKind.TIER.value else "daily_minutes"
    if getattr(settings, field) != (row.new or {}).get("value"):
        raise errors.conflict(_CLOSED)
    setattr(settings, field, (row.old or {}).get("value"))
    settings.updated_at = now
    row.state, row.closed_at, row.closed_by, row.seen_at = ledger.UNDONE, now, access.caller.id, row.seen_at or now


def _target(row: KidAgentAction) -> tuple[TargetKind, str]:
    return TargetKind(row.target_kind), row.target or ""
