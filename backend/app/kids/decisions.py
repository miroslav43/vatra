"""Cine hotărăște dacă un video pornește: aceeași regulă pe server, TV și extensie (WP-K0).

1. DENY pe video → nu. 2. ALLOW pe video → da. 3. DENY pe canal → nu. 4. ALLOW pe canal → da.
5. Canal necunoscut, dar există canale blocate → nu. 6. Altfel: treapta 3 → da, treptele 1–2 → nu. Limita de minute se verifică separat (`usage.py`).
"""

from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, TargetKind
from app.db_kids import KidApproval

OPEN_TIER = 3   # treapta la care se poate porni tot ce nu e blocat


@dataclass(frozen=True)
class Rules:
    """Deciziile tutorilor pentru un copil; în fiecare listă, cele mai noi întâi."""

    tier: int
    by_target: Mapping[tuple[TargetKind, str], KidApproval]

    def decision(self, kind: TargetKind, target: str | None) -> Decision | None:
        row = self.by_target.get((kind, target)) if target else None
        return Decision(row.decision) if row else None

    def targets(self, kind: TargetKind, decision: Decision) -> list[str]:
        return [
            target for (found, target), row in self.by_target.items()
            if found is kind and row.decision == decision.value
        ]

    def video_allowed(self, video_id: str | None, channel_id: str | None) -> bool:
        decision = self.decision(TargetKind.VIDEO, video_id) or self.decision(TargetKind.CHANNEL, channel_id)
        if decision is not None:
            return decision is Decision.ALLOW
        if not channel_id and self.targets(TargetKind.CHANNEL, Decision.DENY):
            return False   # poate fi chiar unul dintre canalele blocate
        return self.tier >= OPEN_TIER

    def topic_for(self, video_id: str | None, channel_id: str | None) -> str | None:
        """Tema aleasă de tutore pentru video; dacă nu are, cea a canalului."""
        for key in ((TargetKind.VIDEO, video_id), (TargetKind.CHANNEL, channel_id)):
            row = self.by_target.get(key) if key[1] else None
            if row is not None and row.topic:
                return row.topic
        return None


def load_rules(db: Session, kid_id: str, tier: int) -> Rules:
    rows = db.scalars(
        select(KidApproval)
        .where(KidApproval.kid_id == kid_id)
        .order_by(KidApproval.updated_at.desc(), KidApproval.id)
    )
    return Rules(tier=tier, by_target={(TargetKind(row.kind), row.target): row for row in rows})
