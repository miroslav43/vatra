"""Semnalele „Țintă” construite pe server: PROPOSAL („aș vrea să vorbim”) și ALL_GOOD (rezumatul).

Ambele trec prin `submit()`, deci prin aceleași reguli și același jurnal. Destinatarul nu e câmp
al semnalului: îl primește poarta separat (`to`) și îl verifică.

- `propose_call`: apăsat de om (`auto=False`), de pe sugestia Legăturii („Anunță-l că vrei să
  vorbiți”). Fără consimțământ, doar către cineva legat de titular (regulile din evaluate.py).
- `send_all_good`: pornit de telefon o dată pe săptămână (`auto=True`): câte un semnal pentru
  fiecare destinatar cu acord ALL_GOOD valid. Idempotent pe `request_id`: signal_id-ul fiecărui
  destinatar se derivă determinist din (titular, request_id, destinatar).
"""

from __future__ import annotations

import hashlib
import re
from dataclasses import dataclass

from sqlalchemy.orm import Session

from app.contracts import GateDecision, ProposalKind, SignalType
from app.db import utcnow
from app.gate.context import load_context
from app.gate.result import GateResult, Reason
from app.gate.submit import submit

_SIGNAL_ID = re.compile(r"[A-Za-z0-9_-]{1,80}")
_ALL_GOOD_PREFIX = "sig_ag_"
_HASH_LENGTH = 32


@dataclass(frozen=True)
class AllGoodCounts:
    period_days: int
    messages_checked: int
    warnings: int
    help_requests: int


@dataclass(frozen=True)
class AllGoodOutcome:
    sent: int
    rejected: int


def propose_call(
    db: Session, subject_id: str, to: str, *, signal_id: str, kind: ProposalKind = ProposalKind.CALL_ME
) -> GateResult:
    """PROPOSAL de la `subject_id` către `to`. Același `signal_id` întoarce rezultatul inițial."""
    if not _SIGNAL_ID.fullmatch(signal_id):
        return GateResult(decision=GateDecision.REJECT, reason=Reason.BAD_VALUE.value, signal_id="")
    signal = {
        "signal_id": signal_id,
        "type": SignalType.PROPOSAL.value,
        "subject_id": subject_id,
        "kind": kind.value,
        "created_at": utcnow().isoformat(),
    }
    return submit(db, signal, auto=False, to=to)


def send_all_good(db: Session, subject_id: str, request_id: str, counts: AllGoodCounts) -> AllGoodOutcome:
    """Câte un ALL_GOOD pentru fiecare destinatar cu acord ALL_GOOD valid acum (fără acord: nimic)."""
    now = utcnow()
    ctx = load_context(db, subject_id)
    recipients = tuple(
        dict.fromkeys(
            grant.recipient_id
            for grant in ctx.grants
            if grant.signal_type == SignalType.ALL_GOOD.value and grant.active_at(now)
        )
    )
    sent = 0
    for recipient_id in recipients:
        signal = {
            "signal_id": all_good_signal_id(subject_id, request_id, recipient_id),
            "type": SignalType.ALL_GOOD.value,
            "subject_id": subject_id,
            "period_days": counts.period_days,
            "messages_checked": counts.messages_checked,
            "warnings": counts.warnings,
            "help_requests": counts.help_requests,
            "created_at": now.isoformat(),
        }
        if submit(db, signal, auto=True, to=recipient_id).allowed:
            sent += 1
    return AllGoodOutcome(sent=sent, rejected=len(recipients) - sent)


def all_good_signal_id(subject_id: str, request_id: str, recipient_id: str) -> str:
    digest = hashlib.sha256(f"{subject_id}:{request_id}:{recipient_id}".encode()).hexdigest()
    return _ALL_GOOD_PREFIX + digest[:_HASH_LENGTH]
