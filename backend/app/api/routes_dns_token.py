"""DNS-ul de familie: adresa DoH a omului (`/shield/dns-token`), cu tokenul de dispozitiv.

Fiecare om își face adresa doar pentru el (nimeni nu creează sau oprește adresa altcuiva,
principiul 8). Doar minorii, ca restul rutelor scutului: adresa aplică și verdictele AI, iar un adult
nu trebuie să poată afla prin ea ce domenii a încercat cineva înainte (verdictele sunt comune).
URL-ul complet se arată o singură dată, la creare; după aceea serverul are doar HMAC-ul.
"""

from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.api.auth import current_member
from app.api.dns_tokens import active_token, doh_url, issue, revoke
from app.contracts_dns import DnsTokenCreated, DnsTokenStatus
from app.contracts import Role
from app.db import Member, get_db

router = APIRouter(tags=["dns"])
log = logging.getLogger("vatra.shield.dns")

_ONLY_MINOR = "Scutul, inclusiv pe laptop, e doar pentru un minor."


def _require_minor(member: Member) -> None:
    if member.role != Role.MINOR.value:
        raise HTTPException(status.HTTP_403_FORBIDDEN, _ONLY_MINOR)


@router.post("/shield/dns-token", response_model=DnsTokenCreated, status_code=status.HTTP_201_CREATED)
def create_dns_token(
    body: EmptyRequest | None = None,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> DnsTokenCreated:
    _require_minor(member)
    token, row = issue(db, member.id)
    db.commit()
    log.info("dns.token_created")
    return DnsTokenCreated(url=doh_url(token), created_at=row.created_at)


@router.get("/shield/dns-token", response_model=DnsTokenStatus)
def get_dns_token(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> DnsTokenStatus:
    row = active_token(db, member.id)
    if row is None:
        return DnsTokenStatus(active=False)
    return DnsTokenStatus(active=True, created_at=row.created_at)


@router.delete("/shield/dns-token", response_model=DnsTokenStatus)
def delete_dns_token(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> DnsTokenStatus:
    """Idempotentă: fără adresă activă răspunde tot `{"active": false}`."""
    revoked = revoke(db, member.id)
    db.commit()
    log.info("dns.token_revoked n=%d", revoked)
    return DnsTokenStatus(active=False)
