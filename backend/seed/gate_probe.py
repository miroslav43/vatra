"""Sonda porții: trimite direct prin `gate.submit()` semnale greșite și afișează decizia.

    python -m seed.gate_probe

Cere familia din seed (`python -m seed.seed`). Fiecare sondă are un `signal_id` nou
(`sig_probe_...`). Toate trebuie respinse, deci nu se creează semnale, incidente, livrări
sau rânduri în outbox; singura urmă permanentă sunt intrările REJECT din jurnal (regula 8),
pe care le vede titularul în `GET /me/journal`. Sonda NOT_AUTO_SEND oprește temporar
`auto_send` pe `grt_maria_andrei` într-un savepoint care se anulează (jurnalul ei se păstrează).
Sondele „Țintă” (PROPOSAL, ALL_GOOD) folosesc același tipar: acordul ALL_GOOD de test al Mariei
către Ioana (sau lipsa lui) există doar în savepoint.
Codul de ieșire: 0 dacă toate deciziile sunt cele așteptate, 1 altfel.
"""

from __future__ import annotations

import sys
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any
from uuid import uuid4

from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app import gate
from app.contracts import GateDecision, ProposalKind, SignalType
from app.db import ConsentGrant, Incident, JournalEntry, Signal, init_db, session_scope, utcnow

MARIA = "mem_maria"
IOANA = "mem_ioana"
ANDREI = "mem_andrei"
GRANT = "grt_maria_andrei"


@dataclass(frozen=True)
class Probe:
    name: str
    expected: str
    run: Callable[[Session], gate.GateResult]


def _signal(**overrides: Any) -> dict[str, Any]:
    """Un HELP_REQUEST corect al Mariei către Andrei, peste care sonda schimbă un câmp."""
    base: dict[str, Any] = {
        "signal_id": f"sig_probe_{uuid4().hex[:12]}",
        "type": SignalType.HELP_REQUEST.value,
        "subject_id": MARIA,
        "situation": "POSSIBLE_BANK_FRAUD",
        "urgency": "high",
        "grant_id": GRANT,
        "grant_version": 1,
        "created_at": utcnow().isoformat(),
    }
    return {**base, **overrides}


def _with_current_version(db: Session, signal: dict[str, Any]) -> dict[str, Any]:
    version = db.scalar(select(ConsentGrant.version).where(ConsentGrant.id == GRANT))
    return {**signal, "grant_version": version if version is not None else 1}


def _extra_field(db: Session) -> gate.GateResult:
    # Valoarea e un text de test; poarta nu o salvează și nu o loghează.
    signal = _with_current_version(db, _signal(transcript="(text de test, nu se salvează)"))
    return gate.submit(db, signal)


def _bad_situation(db: Session) -> gate.GateResult:
    return gate.submit(db, _with_current_version(db, _signal(situation="Mi-a cerut codul de pe card")))


def _missing_field(db: Session) -> gate.GateResult:
    signal = _with_current_version(db, _signal())
    return gate.submit(db, {key: value for key, value in signal.items() if key != "urgency"})


def _no_consent(db: Session) -> gate.GateResult:
    # Ioana despre ea însăși către Andrei, cu un consimțământ care nu e al ei.
    return gate.submit(db, _signal(subject_id=IOANA))


def _unknown_type(db: Session) -> gate.GateResult:
    # ALL_GOOD era tipul necunoscut din sondă până la coloana „Țintă”; acum e cunoscut.
    return gate.submit(db, _signal(type="LOCATION"))


def _keeping_journal(db: Session, prepare: Callable[[], None], run: Callable[[], gate.GateResult]) -> gate.GateResult:
    """`prepare` + `run` într-un savepoint anulat; doar intrările din jurnal ale sondei rămân."""
    savepoint = db.begin_nested()
    prepare()
    result = run()
    db.flush()  # sesiunea are autoflush=False: intrările din jurnal trebuie scrise ca să le citim
    kept = [
        {column.name: getattr(entry, column.name) for column in JournalEntry.__table__.columns}
        for entry in db.scalars(select(JournalEntry).where(JournalEntry.signal_id == result.signal_id))
    ]
    savepoint.rollback()
    db.add_all(JournalEntry(**values) for values in kept)
    return result


def _not_auto_send(db: Session) -> gate.GateResult:
    return _keeping_journal(
        db,
        lambda: db.execute(update(ConsentGrant).where(ConsentGrant.id == GRANT).values(auto_send=False)),
        lambda: gate.submit(db, _with_current_version(db, _signal()), auto=True),
    )


# ------------------------------------------------------------- coloana „Țintă”


def _all_good(subject_id: str = MARIA, **overrides: Any) -> dict[str, Any]:
    base: dict[str, Any] = {
        "signal_id": f"sig_probe_{uuid4().hex[:12]}",
        "type": SignalType.ALL_GOOD.value,
        "subject_id": subject_id,
        "period_days": 7,
        "messages_checked": 3,
        "warnings": 0,
        "help_requests": 0,
        "created_at": utcnow().isoformat(),
    }
    return {**base, **overrides}


def _proposal(subject_id: str) -> dict[str, Any]:
    return {
        "signal_id": f"sig_probe_{uuid4().hex[:12]}",
        "type": SignalType.PROPOSAL.value,
        "subject_id": subject_id,
        "kind": ProposalKind.CALL_ME.value,
        "created_at": utcnow().isoformat(),
    }


def _add_all_good_grant(db: Session) -> None:
    db.add(
        ConsentGrant(
            id=f"grt_probe_{uuid4().hex[:8]}",
            owner_id=MARIA,
            recipient_id=IOANA,
            signal_type=SignalType.ALL_GOOD.value,
            auto_send=True,
            version=1,
            created_at=utcnow(),
        )
    )
    db.flush()


def _drop_all_good_grants(db: Session) -> None:
    db.execute(
        delete(ConsentGrant).where(
            ConsentGrant.owner_id == MARIA, ConsentGrant.signal_type == SignalType.ALL_GOOD.value
        )
    )


def _all_good_extra_field(db: Session) -> gate.GateResult:
    # Cu acord valid, ca să ajungă la lista închisă; textul e de test și nu se salvează.
    return _keeping_journal(
        db,
        lambda: _add_all_good_grant(db),
        lambda: gate.submit(db, _all_good(note="(text de test, nu se salvează)"), auto=True, to=IOANA),
    )


def _all_good_no_consent(db: Session) -> gate.GateResult:
    return _keeping_journal(
        db,
        lambda: _drop_all_good_grants(db),
        lambda: gate.submit(db, _all_good(), auto=True, to=IOANA),
    )


def _all_good_minor(db: Session) -> gate.GateResult:
    return gate.submit(db, _all_good(subject_id=ANDREI), auto=True, to=IOANA)


def _proposal_auto(db: Session) -> gate.GateResult:
    return gate.submit(db, _proposal(MARIA), auto=True, to=IOANA)


def _proposal_not_linked(db: Session) -> gate.GateResult:
    # Andrei și Ioana nu au nicio legătură de sprijin între ei.
    return gate.submit(db, _proposal(ANDREI), to=IOANA)


PROBES: tuple[Probe, ...] = (
    Probe("câmp în plus (transcript)", "EXTRA_FIELD", _extra_field),
    Probe("situation cu text liber", "BAD_SITUATION", _bad_situation),
    Probe("câmp lipsă (urgency)", "MISSING_FIELD", _missing_field),
    Probe("fără consimțământ (Ioana → Andrei)", "NO_CONSENT", _no_consent),
    Probe("tip necunoscut (LOCATION)", "UNKNOWN_TYPE", _unknown_type),
    Probe("automat fără auto_send", "NOT_AUTO_SEND", _not_auto_send),
    Probe("ALL_GOOD cu câmp text în plus", "EXTRA_FIELD", _all_good_extra_field),
    Probe("ALL_GOOD fără acord (Maria → Ioana)", "NO_CONSENT", _all_good_no_consent),
    Probe("ALL_GOOD despre un minor (Andrei)", "MINOR_SUBJECT", _all_good_minor),
    Probe("PROPOSAL automat (Maria → Ioana)", "MANUAL_ONLY", _proposal_auto),
    Probe("PROPOSAL fără legătură (Andrei → Ioana)", "NOT_LINKED", _proposal_not_linked),
)


def main() -> int:
    init_db()
    failures = 0
    with session_scope() as db:
        if db.get(ConsentGrant, GRANT) is None:
            print("Lipsește familia de demo: rulează întâi `python -m seed.seed`.")
            return 1
        signals_before = db.query(Signal).count()
        incidents_before = db.query(Incident).count()
        for probe in PROBES:
            result = probe.run(db)
            ok = result.decision is GateDecision.REJECT and result.reason == probe.expected
            failures += 0 if ok else 1
            print(
                f"{'OK  ' if ok else 'FAIL'} {probe.name:<42} → {result.decision.value} "
                f"{result.reason or '-':<14} (așteptat REJECT {probe.expected})"
            )
        if db.query(Signal).count() != signals_before or db.query(Incident).count() != incidents_before:
            print("FAIL o sondă a creat un semnal sau un incident")
            failures += 1
    print("toate respinse, cu motivul așteptat" if failures == 0 else f"{failures} sonde greșite")
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
