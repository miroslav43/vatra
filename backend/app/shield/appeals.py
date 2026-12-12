"""Contestațiile și coada de verificare (`domain_appeals`), fără identitatea membrului.

- `create_appeal`: butonul „Cred că e o greșeală” de pe telefonul minorului; regula rămâne
  activă până la rezolvare.
- `queue_auto_review`: un verdict WARN pune domeniul în coadă cu motivul „verificare automată”,
  o singură dată cât timp există deja o intrare deschisă pentru el.
"""

from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import AppealStatus, DomainAppeal, new_id, utcnow

AUTO_REVIEW_REASON = "verificare automată"
APPEAL_ID_PREFIX = "apl"


def _insert(db: Session, domain: str, reason: str) -> str:
    appeal_id = new_id(APPEAL_ID_PREFIX)
    db.add(
        DomainAppeal(
            id=appeal_id,
            domain=domain,
            reason=reason,
            status=AppealStatus.OPEN.value,
            created_at=utcnow(),
        )
    )
    return appeal_id


def create_appeal(db: Session, domain: str, reason: str) -> str:
    """Rând nou în domain_appeals; întoarce appeal_id. Apelantul face commit."""
    return _insert(db, domain, reason.strip())


def queue_auto_review(db: Session, domain: str) -> str | None:
    """Pune domeniul în coada de verificare, dacă nu e deja acolo. Apelantul face commit."""
    existing = db.scalar(
        select(DomainAppeal.id).where(
            DomainAppeal.domain == domain,
            DomainAppeal.status == AppealStatus.OPEN.value,
            DomainAppeal.reason == AUTO_REVIEW_REASON,
        )
    )
    if existing is not None:
        return None
    return _insert(db, domain, AUTO_REVIEW_REASON)
