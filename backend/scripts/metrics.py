"""Măsurile din specificație care se citesc din bază, agregate și fără nume.

    python -m scripts.metrics            # tabelul, în română
    python -m scripts.metrics --json     # aceleași numere, ca JSON

- Timpul de răspuns al omului de sprijin: de la crearea livrării către omul care a preluat
  (rândul PUSH din outbox, scris în aceeași tranzacție cu livrarea; altfel deschiderea
  incidentului) până la `accept`. Mediana și p90 (rangul cel mai apropiat), în secunde.
- Contestațiile acceptate: blocări anulate de recenzent, din totalul contestațiilor minorilor
  (`/v1/review/stats`); verificările automate (avertizările AI) se numără separat.
- Scutul: câte domenii blochează, după sursă, și ce a schimbat sincronizarea ONJN.

Scriptul doar citește. Nu afișează domenii, nume sau id-uri.
"""

from __future__ import annotations

import argparse
import json
import math
import statistics
from collections.abc import Sequence
from dataclasses import asdict, dataclass

from sqlalchemy import and_, func, select
from sqlalchemy.orm import Session

from app.contracts import Category, VerdictSource
from app.db import Delivery, DomainVerdict, Incident, Outbox, OutboxKind, Signal, session_scope
from app.db_shield_lists import ListOrigin, ShieldListMembership
from app.shield.review import review_stats

P90 = 0.9


@dataclass(frozen=True)
class ResponseTimes:
    incidents: int  # cereri de ajutor (HELP_REQUEST și HELP_NOW)
    accepted: int  # preluate de un om de sprijin
    median_s: float | None
    p90_s: float | None
    by_type: dict[str, dict[str, float | int | None]]


def _percentile(values: Sequence[float], ratio: float) -> float | None:
    """Rangul cel mai apropiat: cea mai mică valoare care acoperă `ratio` din observații."""
    if not values:
        return None
    ordered = sorted(values)
    return ordered[max(math.ceil(ratio * len(ordered)) - 1, 0)]


def _summary(values: Sequence[float]) -> dict[str, float | int | None]:
    return {
        "n": len(values),
        "median_s": round(statistics.median(values), 1) if values else None,
        "p90_s": round(p, 1) if (p := _percentile(values, P90)) is not None else None,
    }


def _sent_at():
    """Momentul livrării către omul care a preluat: rândul PUSH al livrării lui."""
    return (
        select(func.min(Outbox.created_at))
        .join(Delivery, Delivery.id == Outbox.payload["delivery_id"].astext)
        .where(
            Outbox.kind == OutboxKind.PUSH.value,
            Delivery.signal_id == Incident.signal_id,
            Delivery.recipient_id == Incident.assigned_helper_id,
        )
        .scalar_subquery()
    )


def response_times(db: Session) -> ResponseTimes:
    total = db.scalar(select(func.count()).select_from(Incident)) or 0
    rows = db.execute(
        select(Signal.type, Incident.opened_at, Incident.accepted_at, _sent_at())
        .join(Signal, Signal.signal_id == Incident.signal_id)
        .where(Incident.accepted_at.is_not(None))
    ).all()
    by_type: dict[str, list[float]] = {}
    for kind, opened_at, accepted_at, sent_at in rows:
        start = sent_at or opened_at
        seconds = max((accepted_at - start).total_seconds(), 0.0)
        by_type[kind] = [*by_type.get(kind, []), seconds]
    everything = [value for values in by_type.values() for value in values]
    overall = _summary(everything)
    return ResponseTimes(
        incidents=total,
        accepted=len(everything),
        median_s=overall["median_s"],
        p90_s=overall["p90_s"],
        by_type={kind: _summary(values) for kind, values in sorted(by_type.items())},
    )


def shield_counts(db: Session) -> dict[str, int]:
    def count(*conditions) -> int:
        return db.scalar(select(func.count()).select_from(DomainVerdict).where(*conditions)) or 0

    def members(origin: ListOrigin) -> int:
        return db.scalar(
            select(func.count()).select_from(ShieldListMembership)
            .where(ShieldListMembership.origin == origin.value)
        ) or 0

    blocking = DomainVerdict.category != Category.NONE.value
    return {
        "list_blocking": count(DomainVerdict.source == VerdictSource.LIST.value, blocking),
        "list_lifted_by_sync": count(DomainVerdict.source == VerdictSource.LIST.value, ~blocking),
        "list_added_by_sync": members(ListOrigin.SYNC),
        "ai_verdicts": count(DomainVerdict.source == VerdictSource.AI.value),
        "review_allow": count(and_(DomainVerdict.source == VerdictSource.REVIEW.value, ~blocking)),
        "review_block": count(and_(DomainVerdict.source == VerdictSource.REVIEW.value, blocking)),
    }


def _seconds(value: float | None) -> str:
    return "—" if value is None else f"{value:.1f} s".replace(".", ",")


def _pct(value: float | None) -> str:
    return "—" if value is None else f"{value:.1f}%".replace(".", ",")


def print_report(times: ResponseTimes, stats: dict, shield: dict[str, int]) -> None:
    appeals, auto = stats["appeals"], stats["auto_reviews"]
    print("Timpul de răspuns al omului de sprijin (de la livrare la preluare):")
    print(f"  cereri: {times.incidents}, preluate: {times.accepted}")
    print(f"  mediana: {_seconds(times.median_s)}, p90: {_seconds(times.p90_s)}")
    for kind, summary in times.by_type.items():
        print(f"  {kind}: n={summary['n']}, mediana {_seconds(summary['median_s'])}, "
              f"p90 {_seconds(summary['p90_s'])}")
    print("\nContestațiile (minorii, „Cred că e o greșeală”):")
    print(f"  total {appeals['total']}, acceptate {appeals['accepted']}, respinse {appeals['rejected']}, "
          f"deschise {appeals['open']}; acceptate din total: {_pct(appeals['accepted_pct'])}")
    print(f"  verificări automate (avertizări AI): total {auto['total']}, acceptate {auto['accepted']}, "
          f"respinse {auto['rejected']}, deschise {auto['open']}")
    print("\nScutul (domenii în domain_verdicts):")
    print(f"  liste, blochează: {shield['list_blocking']}; scoase din ONJN de sincronizare: "
          f"{shield['list_lifted_by_sync']}; adăugate de sincronizare: {shield['list_added_by_sync']}")
    print(f"  verdicte AI: {shield['ai_verdicts']}; decizii ale recenzentului: "
          f"{shield['review_allow']} deblocate, {shield['review_block']} blocate")


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="python -m scripts.metrics", description=__doc__.splitlines()[0])
    parser.add_argument("--json", action="store_true", help="numerele ca JSON")
    args = parser.parse_args(argv)
    with session_scope() as db:
        times = response_times(db)
        stats = review_stats(db).model_dump()
        shield = shield_counts(db)
    if args.json:
        print(json.dumps({"helper_response": asdict(times), "appeals": stats, "shield": shield}, indent=2))
    else:
        print_report(times, stats, shield)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
