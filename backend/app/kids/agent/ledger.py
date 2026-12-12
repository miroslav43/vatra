"""Registrul agentului: ce a hotărât el, ce a întors un tutore și de ce ținte nu se mai atinge.

Regula: agentul hotărăște doar pe o țintă la care niciun om n-a spus nimic. O decizie a unui tutore, un „Întoarce”
sau o decizie ștearsă din listă închid ținta pentru agent, definitiv. Funcțiile nu fac commit; țintele nu intră în log.
"""

from __future__ import annotations

from datetime import datetime
from typing import Any

from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.contracts_agent import AGENT_REASON_MAX, AgentActionKind, AgentActionState
from app.contracts_kids import TargetKind
from app.db import new_id
from app.db_agent import KidAgentAction
from app.db_kids import KidApproval

ACTIVE = AgentActionState.ACTIVE.value
UNDONE = AgentActionState.UNDONE.value
REPLACED = AgentActionState.REPLACED.value
SUPERSEDED = "SUPERSEDED"    # agentul și-a schimbat singur o decizie mai veche; nu se arată
HANDS_OFF = "HANDS_OFF"      # `kind` pentru o decizie ștearsă de un om; nu se arată
BY_HUMAN = (UNDONE, REPLACED)


def record(
    db: Session,
    kid_id: str,
    kind: AgentActionKind,
    reason: str,
    now: datetime,
    *,
    target: tuple[TargetKind, str] | None = None,
    old: dict[str, Any] | None = None,
    new: dict[str, Any] | None = None,
) -> KidAgentAction:
    """O decizie nouă a agentului; cea veche, pe aceeași țintă sau de același fel, nu mai e în vigoare."""
    same = (
        (KidAgentAction.target_kind == target[0].value, KidAgentAction.target == target[1])
        if target
        else (KidAgentAction.kind == kind.value,)
    )
    db.execute(
        update(KidAgentAction)
        .where(KidAgentAction.kid_id == kid_id, KidAgentAction.state == ACTIVE, *same)
        .values(state=SUPERSEDED, closed_at=now)
    )
    row = KidAgentAction(
        id=new_id("act"),
        kid_id=kid_id,
        kind=kind.value,
        target_kind=target[0].value if target else None,
        target=target[1] if target else None,
        old=old,
        new=new,
        reason=reason[:AGENT_REASON_MAX],
        state=ACTIVE,
        created_at=now,
    )
    db.add(row)
    db.flush()
    return row


def human_decided(
    db: Session, kid_id: str, kind: TargetKind, target: str, guardian_id: str, now: datetime, state: str = REPLACED
) -> bool:
    """Un tutore a hotărât el pe țintă: decizia agentului, dacă era una, se închide. Spune dacă era."""
    closed = db.execute(
        update(KidAgentAction)
        .where(*_on_target(kid_id, kind, target), KidAgentAction.state == ACTIVE)
        .values(state=state, closed_at=now, closed_by=guardian_id, seen_at=func.coalesce(KidAgentAction.seen_at, now))
    )
    return bool(closed.rowcount)


def hands_off(db: Session, kid_id: str, kind: TargetKind, target: str, guardian_id: str, now: datetime) -> None:
    """Un tutore și-a șters propria decizie: agentul nu o pune la loc a doua zi."""
    if _closed_by_human(db, kid_id, kind, target):
        return
    db.add(
        KidAgentAction(
            id=new_id("act"), kid_id=kid_id, kind=HANDS_OFF, target_kind=kind.value, target=target,
            state=REPLACED, created_at=now, closed_at=now, closed_by=guardian_id, seen_at=now,
        )
    )
    db.flush()


def tier_refused(db: Session, kid_id: str, guardian_id: str, now: datetime) -> None:
    """„Nu” la o propunere de treaptă: ca după „Întoarce”, agentul nu mai schimbă treapta până la noi limite."""
    db.add(
        KidAgentAction(
            id=new_id("act"), kid_id=kid_id, kind=AgentActionKind.TIER.value, state=UNDONE,
            created_at=now, closed_at=now, closed_by=guardian_id, seen_at=now,      # fără motiv: nu apare în jurnal
        )
    )
    db.flush()


def replace_value(db: Session, kid_id: str, kind: AgentActionKind, guardian_id: str, now: datetime) -> None:
    """Un tutore a schimbat el minutele sau treapta."""
    db.execute(
        update(KidAgentAction)
        .where(KidAgentAction.kid_id == kid_id, KidAgentAction.kind == kind.value, KidAgentAction.state == ACTIVE)
        .values(
            state=REPLACED, closed_at=now, closed_by=guardian_id, seen_at=func.coalesce(KidAgentAction.seen_at, now)
        )
    )


def is_free(db: Session, kid_id: str, kind: TargetKind, target: str) -> bool:
    """Niciun om n-a hotărât aici. O decizie proprie, încă în vigoare, agentul și-o poate schimba."""
    if _closed_by_human(db, kid_id, kind, target):
        return False
    decided = db.scalar(
        select(KidApproval.id).where(
            KidApproval.kid_id == kid_id, KidApproval.kind == kind.value, KidApproval.target == target
        )
    )
    return decided is None or active_on(db, kid_id, kind, target) is not None


def active_on(db: Session, kid_id: str, kind: TargetKind, target: str) -> KidAgentAction | None:
    return db.scalar(
        select(KidAgentAction).where(*_on_target(kid_id, kind, target), KidAgentAction.state == ACTIVE)
    )


def active_targets(db: Session, kid_id: str) -> set[tuple[str, str]]:
    """Țintele pe care le-a hotărât agentul, pentru lista de aprobări."""
    return {
        (kind, target)
        for kind, target in db.execute(
            select(KidAgentAction.target_kind, KidAgentAction.target).where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.state == ACTIVE,
                KidAgentAction.target.is_not(None),
            )
        )
    }


def count_since(db: Session, kid_id: str, kind: AgentActionKind, since: datetime) -> int:
    """Câte decizii de felul acesta a luat, chiar dacă între timp au fost întoarse."""
    return (
        db.scalar(
            select(func.count()).select_from(KidAgentAction).where(
                KidAgentAction.kid_id == kid_id, KidAgentAction.kind == kind.value, KidAgentAction.created_at >= since
            )
        )
        or 0
    )


def unseen(db: Session, kid_id: str, after: datetime | None = None) -> int:
    """Decizii în vigoare pe care niciun tutore nu le-a văzut."""
    newer = (KidAgentAction.created_at > after,) if after else ()
    return (
        db.scalar(
            select(func.count()).select_from(KidAgentAction).where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.state == ACTIVE,
                KidAgentAction.seen_at.is_(None),
                KidAgentAction.reason.is_not(None),
                *newer,
            )
        )
        or 0
    )


def _on_target(kid_id: str, kind: TargetKind, target: str) -> tuple[Any, ...]:
    return (
        KidAgentAction.kid_id == kid_id,
        KidAgentAction.target_kind == kind.value,
        KidAgentAction.target == target,
    )


def _closed_by_human(db: Session, kid_id: str, kind: TargetKind, target: str) -> bool:
    return (
        db.scalar(
            select(KidAgentAction.id)
            .where(*_on_target(kid_id, kind, target), KidAgentAction.state.in_(BY_HUMAN))
            .limit(1)
        )
        is not None
    )
