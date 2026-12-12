"""Video-ul și canalul lui: ce a hotărât un om despre unul contează și pentru celălalt.

Pe dispozitiv, o decizie pe video bate una pe canal (`decisions.py`). Agentul nu se folosește de asta ca să ocolească
un părinte: nu permite un video de pe un canal oprit sau întors, nu oprește un video de pe un canal permis de un om și
nu deschide tot canalul unui video scos de un om. Canalul unui video se știe din cache-ul YouTube.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, TargetKind
from app.db_agent import KidAgentAction
from app.db_kids import KidApproval, YoutubeItem
from app.kids.agent import ledger

_VIDEO, _CHANNEL = TargetKind.VIDEO.value, TargetKind.CHANNEL.value


def against_human(
    db: Session, kid_id: str, kind: TargetKind, target: str, decision: Decision, channel_id: str | None
) -> bool:
    """Decizia asta a agentului ar trece peste una a unui om, luată pe canal sau pe un video de pe el?"""
    if kind is TargetKind.VIDEO and decision is Decision.ALLOW:
        closed = _closed_channels(db, kid_id)
        return bool(closed) and (channel_id is None or channel_id in closed)
    if kind is TargetKind.VIDEO:
        return channel_id in _approvals(db, kid_id, Decision.ALLOW, by_human=True)
    if kind is TargetKind.CHANNEL and decision is Decision.ALLOW:
        return _has_closed_video(db, kid_id, target)
    return False


def _closed_channels(db: Session, kid_id: str) -> set[str]:
    """Oprite de oricine, sau scoase ori întoarse de un om și nepermise de atunci."""
    touched = set(
        db.scalars(
            select(KidAgentAction.target).where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.target_kind == _CHANNEL,
                KidAgentAction.state.in_(ledger.BY_HUMAN),
            )
        )
    )
    return (touched - _approvals(db, kid_id, Decision.ALLOW)) | _approvals(db, kid_id, Decision.DENY)


def _approvals(db: Session, kid_id: str, decision: Decision, by_human: bool = False) -> set[str]:
    human = (KidApproval.decided_by.is_not(None),) if by_human else ()
    return set(
        db.scalars(
            select(KidApproval.target).where(
                KidApproval.kid_id == kid_id,
                KidApproval.kind == _CHANNEL,
                KidApproval.decision == decision.value,
                *human,
            )
        )
    )


def _on_channel(channel_id: str):
    return select(YoutubeItem.youtube_id).where(YoutubeItem.kind == _VIDEO, YoutubeItem.channel_id == channel_id)


def _has_closed_video(db: Session, kid_id: str, channel_id: str) -> bool:
    return (
        db.scalar(
            select(KidAgentAction.id)
            .where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.target_kind == _VIDEO,
                KidAgentAction.state.in_(ledger.BY_HUMAN),
                KidAgentAction.target.in_(_on_channel(channel_id)),
            )
            .limit(1)
        )
        is not None
    )


def close_videos(db: Session, kid_id: str, channel_id: str, now: datetime, guardian_id: str | None = None) -> None:
    """Canalul s-a oprit: video-urile de pe el permise de agent se închid și ele, altfel ar porni în continuare.

    Cele permise de un om rămân: el le-a ales unul câte unul. `guardian_id` gol = canalul l-a oprit agentul.
    """
    videos = db.scalars(
        delete(KidApproval)
        .where(
            KidApproval.kid_id == kid_id,
            KidApproval.kind == _VIDEO,
            KidApproval.decision == Decision.ALLOW.value,
            KidApproval.decided_by.is_(None),
            KidApproval.target.in_(_on_channel(channel_id)),
        )
        .returning(KidApproval.target)
    ).all()
    for video_id in videos:
        if guardian_id is not None:
            ledger.human_decided(db, kid_id, TargetKind.VIDEO, video_id, guardian_id, now)
            continue
        db.execute(
            update(KidAgentAction)
            .where(
                KidAgentAction.kid_id == kid_id,
                KidAgentAction.target_kind == _VIDEO,
                KidAgentAction.target == video_id,
                KidAgentAction.state == ledger.ACTIVE,
            )
            .values(state=ledger.SUPERSEDED, closed_at=now)
        )
