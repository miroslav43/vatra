"""Poarta de consimțământ: regulile 1–10 din ARCHITECTURE, ca funcție pură.

Fără model, fără rețea, fără bază de date (regulile 2 și 10): primește semnalul, contextul
încărcat dinainte și ora, și întoarce decizia. Ordinea verificărilor:

  0. `type` cunoscut (altfel nu se știe ce reguli se aplică)          → MISSING_FIELD / UNKNOWN_TYPE
  1. HELP_REQUEST: consimțământ activ pentru titular, destinatar, tip  → NO_CONSENT / REVOKED / EXPIRED
     (câmpurile de care are nevoie regula: subject_id, grant_id, grant_version → MISSING_FIELD / BAD_VALUE)
     ALL_GOOD: nu despre un minor (principiul 6: familia vede despre minor doar dacă protecția
     merge)                                                            → MINOR_SUBJECT
     apoi consimțământ ALL_GOOD activ titular → destinatar (`to`), cu `auto_send`, fiindcă
     rezumatul pleacă automat, săptămânal                              → NO_CONSENT / REVOKED / EXPIRED / NOT_AUTO_SEND
  2. doar câmpurile din lista închisă, cu tipurile lor                 → EXTRA_FIELD / MISSING_FIELD / BAD_VALUE
     (PROPOSAL: `kind` din catalogul ProposalKind; ALL_GOOD: doar întregi, în limite)
  3. `situation` din catalog                                           → BAD_SITUATION
  4. HELP_NOW: toți oamenii de sprijin activi, fără alt consimțământ   → NO_RECIPIENT
     (HELP_REQUEST și ALL_GOOD: destinatarul consimțământului trebuie să fie om de sprijin activ → NO_RECIPIENT)
     PROPOSAL: destinatarul (`to`) legat de titular prin `support_links` activ, în oricare sens,
     din aceeași familie                                               → NO_RECIPIENT / NOT_LINKED
  5. SHIELD_STATUS: doar despre un minor, către adulții familiei       → NO_CONSENT / NO_RECIPIENT
  6. HELP_REQUEST automat: doar cu `auto_send`                         → NOT_AUTO_SEND
  7. nimic despre un adult fără regula lui: HELP_NOW automat           → NOT_AUTO_SEND
     PROPOSAL automat (pleacă doar când omul apasă un buton)           → MANUAL_ONLY
  8. jurnalul (în submit.py), 9. accesul la citire (family/access.py), 10. această funcție e pură.

PROPOSAL nu cere consimțământ: e o acțiune explicită a titularului de fiecare dată (ca HELP_NOW),
deci regula aleasă de el (principiul 5, regula 7) este chiar apăsarea butonului; de aceea un
PROPOSAL automat se respinge. Destinatarul semnalelor PROPOSAL și ALL_GOOD nu e câmp al semnalului:
îl dă apelantul (`to`), iar poarta îl verifică (legătura, respectiv acordul).
"""

from __future__ import annotations

import re
from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

from app.contracts import SIGNAL_FIELDS, GateDecision, ProposalKind, Situation, SignalType, Urgency
from app.contracts_signals import ALL_GOOD_COUNT_MAX, ALL_GOOD_PERIOD_MAX, ALL_GOOD_PERIOD_MIN
from app.family.records import SignalRecord
from app.gate.context import GateContext, GrantInfo, MemberInfo
from app.gate.result import Reason

# Ordinea în care apar numele câmpurilor în jurnal.
FIELD_ORDER: tuple[str, ...] = (
    "signal_id", "type", "subject_id", "situation", "urgency",
    "grant_id", "grant_version", "active", "kind",
    "period_days", "messages_checked", "warnings", "help_requests", "created_at",
)
KNOWN_FIELDS: frozenset[str] = frozenset().union(*SIGNAL_FIELDS.values())
_ID = re.compile(r"[A-Za-z0-9_-]{1,80}")
_SITUATIONS = frozenset(item.value for item in Situation)
_URGENCIES = frozenset(item.value for item in Urgency)
_TYPES = frozenset(item.value for item in SignalType)
_PROPOSAL_KINDS = frozenset(item.value for item in ProposalKind)
_COUNT_FIELDS: tuple[str, ...] = ("messages_checked", "warnings", "help_requests")


@dataclass(frozen=True)
class Evaluation:
    decision: GateDecision
    reason: str | None
    signal_id: str                  # "" dacă lipsește sau are formă greșită
    signal_type: SignalType | None  # None dacă tipul lipsește sau e necunoscut
    subject_id: str | None          # doar dacă titularul există în context
    fields: tuple[str, ...]         # numele câmpurilor cunoscute trimise (niciodată valorile)
    recipients: tuple[str, ...] = ()  # ALLOW: toți destinatarii; REJECT: destinatarul vizat, dacă se știe
    grant_version: int | None = None
    record: SignalRecord | None = None  # doar la ALLOW


class _Rejected(Exception):
    def __init__(self, reason: Reason, grant: GrantInfo | None = None) -> None:
        super().__init__(reason.value)
        self.reason = reason
        self.grant = grant


def evaluate(
    signal: Mapping[str, Any],
    ctx: GateContext,
    now: datetime,
    *,
    auto: bool = False,
    to: str | None = None,
) -> Evaluation:
    """ALLOW sau REJECT, cu motivul; `auto=True` pentru un semnal pornit fără apăsarea omului.

    `to`: destinatarul ales de apelant, doar pentru PROPOSAL și ALL_GOOD (celelalte tipuri își
    iau destinatarii din reguli: consimțământul din semnal, legăturile, adulții familiei).
    """
    if not isinstance(signal, Mapping):
        return Evaluation(GateDecision.REJECT, Reason.BAD_VALUE.value, "", None, None, ())
    signal_id = safe_id(signal.get("signal_id"))
    signal_type = _known_type(signal.get("type"))
    subject = _known_subject(signal.get("subject_id"), ctx)
    fields = tuple(name for name in FIELD_ORDER if name in signal)
    try:
        record, recipients, grant = _apply_rules(signal, ctx, now, auto, to)
    except _Rejected as rejected:
        grant = rejected.grant
        return Evaluation(
            decision=GateDecision.REJECT,
            reason=rejected.reason.value,
            signal_id=signal_id,
            signal_type=signal_type,
            subject_id=subject.id if subject else None,
            fields=fields,
            recipients=_rejected_recipients(grant, signal_type, ctx, to),
            grant_version=grant.version if grant else None,
        )
    return Evaluation(
        decision=GateDecision.ALLOW,
        reason=None,
        signal_id=record.signal_id,
        signal_type=SignalType(record.type),
        subject_id=record.subject_id,
        fields=fields,
        recipients=recipients,
        grant_version=grant.version if grant else None,
        record=record,
    )


def _rejected_recipients(
    grant: GrantInfo | None, signal_type: SignalType | None, ctx: GateContext, to: str | None
) -> tuple[str, ...]:
    """Destinatarul vizat, pentru jurnal: al consimțământului sau `to`, dacă e din familia titularului."""
    if grant is not None:
        return (grant.recipient_id,)
    if signal_type in (SignalType.PROPOSAL, SignalType.ALL_GOOD) and to is not None and to in ctx.family:
        return (to,)
    return ()


def _apply_rules(
    signal: Mapping[str, Any], ctx: GateContext, now: datetime, auto: bool, to: str | None
) -> tuple[SignalRecord, tuple[str, ...], GrantInfo | None]:
    signal_type = _rule0_type(signal)
    grant: GrantInfo | None = None
    if signal_type is SignalType.HELP_REQUEST:
        grant = _rule1_consent(signal, ctx, now)
    elif signal_type is SignalType.ALL_GOOD:
        grant = _rule1_all_good(signal, ctx, now, to)
    record = _rule2_fields(signal, signal_type, grant)
    _rule3_situation(signal, signal_type, grant)
    subject = _known_subject(record.subject_id, ctx)
    recipients = _rules4_5_recipients(signal_type, subject, ctx, grant, to)
    _rules6_7_auto(signal_type, grant, auto)
    return record, recipients, grant


# ------------------------------------------------------------------- regulile


def _rule0_type(signal: Mapping[str, Any]) -> SignalType:
    if "type" not in signal:
        raise _Rejected(Reason.MISSING_FIELD)
    signal_type = _known_type(signal["type"])
    if signal_type is None:
        raise _Rejected(Reason.UNKNOWN_TYPE)
    return signal_type


def _rule1_consent(signal: Mapping[str, Any], ctx: GateContext, now: datetime) -> GrantInfo:
    """Regula 1: consimțământ activ (neexpirat, nerevocat) pentru titular, destinatar și tip."""
    subject_id = _id_field(signal, "subject_id")
    grant_id = _id_field(signal, "grant_id")
    version = _int_field(signal, "grant_version")
    subject = _known_subject(subject_id, ctx)
    grant = ctx.grant(grant_id) if subject is not None else None
    if grant is None or grant.owner_id != subject_id or grant.signal_type != SignalType.HELP_REQUEST.value:
        raise _Rejected(Reason.NO_CONSENT)
    if grant.revoked_at is not None:
        raise _Rejected(Reason.REVOKED, grant)
    if grant.expires_at is not None and grant.expires_at <= now:
        raise _Rejected(Reason.EXPIRED, grant)
    if grant.version != version:
        # Semnalul se referă la o versiune veche a consimțământului: titularul l-a schimbat între timp.
        raise _Rejected(Reason.NO_CONSENT, grant)
    return grant


def _rule1_all_good(signal: Mapping[str, Any], ctx: GateContext, now: datetime, to: str | None) -> GrantInfo:
    """Regula 1 pentru ALL_GOOD: niciodată despre un minor; altfel acordul ALL_GOOD activ, cu auto_send."""
    subject = _known_subject(_id_field(signal, "subject_id"), ctx)
    if subject is not None and subject.minor:
        raise _Rejected(Reason.MINOR_SUBJECT)
    grants = ctx.grants_for(to, SignalType.ALL_GOOD.value) if subject is not None and to else ()
    if not grants:
        raise _Rejected(Reason.NO_CONSENT)
    grant = next((g for g in grants if g.active_at(now)), None)
    if grant is None:
        latest = grants[-1]
        raise _Rejected(Reason.REVOKED if latest.revoked_at is not None else Reason.EXPIRED, latest)
    if not grant.auto_send:
        raise _Rejected(Reason.NOT_AUTO_SEND, grant)
    return grant


def _rule2_fields(signal: Mapping[str, Any], signal_type: SignalType, grant: GrantInfo | None) -> SignalRecord:
    """Regula 2: lista închisă. Un câmp în plus respinge tot semnalul."""
    allowed = SIGNAL_FIELDS[signal_type]
    keys = set(signal.keys())
    if any(not isinstance(key, str) for key in keys) or keys - allowed:
        raise _Rejected(Reason.EXTRA_FIELD, grant)
    if allowed - keys:
        raise _Rejected(Reason.MISSING_FIELD, grant)
    try:
        return SignalRecord(
            signal_id=_id_field(signal, "signal_id"),
            type=signal_type.value,
            subject_id=_id_field(signal, "subject_id"),
            created_at=_datetime_field(signal, "created_at"),
            situation=signal.get("situation") if signal_type is SignalType.HELP_REQUEST else None,
            urgency=_urgency_field(signal) if "urgency" in allowed else None,
            grant_id=_id_field(signal, "grant_id") if "grant_id" in allowed else None,
            grant_version=_int_field(signal, "grant_version") if "grant_version" in allowed else None,
            active=_bool_field(signal, "active") if "active" in allowed else None,
            kind=_kind_field(signal) if "kind" in allowed else None,
            **_counts(signal, allowed),
        )
    except _Rejected as rejected:
        raise _Rejected(rejected.reason, grant) from None


def _rule3_situation(signal: Mapping[str, Any], signal_type: SignalType, grant: GrantInfo | None) -> None:
    """Regula 3: `situation` vine din catalog; textul liber este respins."""
    if signal_type is not SignalType.HELP_REQUEST:
        return
    situation = signal.get("situation")
    if not isinstance(situation, str) or situation not in _SITUATIONS:
        raise _Rejected(Reason.BAD_SITUATION, grant)


def _rules4_5_recipients(
    signal_type: SignalType,
    subject: MemberInfo | None,
    ctx: GateContext,
    grant: GrantInfo | None,
    to: str | None,
) -> tuple[str, ...]:
    if signal_type in (SignalType.HELP_REQUEST, SignalType.ALL_GOOD):
        if grant is None or subject is None or grant.recipient_id not in ctx.helpers:
            raise _Rejected(Reason.NO_RECIPIENT, grant)
        return (grant.recipient_id,)
    if signal_type is SignalType.HELP_NOW:
        # Regula 4: către toți oamenii de sprijin activi, fără alt consimțământ.
        if subject is None or not ctx.helpers:
            raise _Rejected(Reason.NO_RECIPIENT)
        return ctx.helpers
    if signal_type is SignalType.PROPOSAL:
        # Fără consimțământ (acțiune explicită), dar doar către cineva legat de titular.
        if subject is None or not to:
            raise _Rejected(Reason.NO_RECIPIENT)
        if not ctx.linked(to):
            raise _Rejected(Reason.NOT_LINKED)
        return (to,)
    # Regula 5: SHIELD_STATUS doar pentru un minor, către adulții familiei (regula 7 pentru adulți).
    if subject is None or not subject.minor:
        raise _Rejected(Reason.NO_CONSENT)
    if not ctx.adults:
        raise _Rejected(Reason.NO_RECIPIENT)
    return ctx.adults


def _rules6_7_auto(signal_type: SignalType, grant: GrantInfo | None, auto: bool) -> None:
    if not auto:
        return
    if signal_type is SignalType.HELP_REQUEST and grant is not None and not grant.auto_send:
        raise _Rejected(Reason.NOT_AUTO_SEND, grant)  # regula 6
    if signal_type is SignalType.HELP_NOW:
        raise _Rejected(Reason.NOT_AUTO_SEND)  # regula 7: „Ajutor acum” pleacă doar apăsat de om
    if signal_type is SignalType.PROPOSAL:
        raise _Rejected(Reason.MANUAL_ONLY)  # regula 7: propunerea pleacă doar apăsată de om


# ------------------------------------------------------------------ câmpurile


def _known_type(value: object) -> SignalType | None:
    if isinstance(value, str) and value in _TYPES:
        return SignalType(value)
    return None


def _known_subject(value: object, ctx: GateContext) -> MemberInfo | None:
    if ctx.subject is not None and isinstance(value, str) and value == ctx.subject.id:
        return ctx.subject
    return None


def safe_id(value: object) -> str:
    return value if isinstance(value, str) and _ID.fullmatch(value) else ""


def _id_field(signal: Mapping[str, Any], name: str) -> str:
    if name not in signal:
        raise _Rejected(Reason.MISSING_FIELD)
    value = signal[name]
    if not isinstance(value, str) or not _ID.fullmatch(value):
        raise _Rejected(Reason.BAD_VALUE)
    return value


def _int_field(signal: Mapping[str, Any], name: str, low: int | None = None, high: int | None = None) -> int:
    if name not in signal:
        raise _Rejected(Reason.MISSING_FIELD)
    value = signal[name]
    if isinstance(value, bool) or not isinstance(value, int):
        raise _Rejected(Reason.BAD_VALUE)
    if (low is not None and value < low) or (high is not None and value > high):
        raise _Rejected(Reason.BAD_VALUE)
    return value


def _counts(signal: Mapping[str, Any], allowed: frozenset[str]) -> dict[str, int]:
    """ALL_GOOD: doar numere întregi, în limite (perioada 1–31 de zile, contoarele 0–10000)."""
    if "period_days" not in allowed:
        return {}
    counts = {"period_days": _int_field(signal, "period_days", ALL_GOOD_PERIOD_MIN, ALL_GOOD_PERIOD_MAX)}
    for name in _COUNT_FIELDS:
        counts[name] = _int_field(signal, name, 0, ALL_GOOD_COUNT_MAX)
    return counts


def _bool_field(signal: Mapping[str, Any], name: str) -> bool:
    value = signal.get(name)
    if not isinstance(value, bool):
        raise _Rejected(Reason.BAD_VALUE)
    return value


def _urgency_field(signal: Mapping[str, Any]) -> str:
    value = signal.get("urgency")
    if not isinstance(value, str) or value not in _URGENCIES:
        raise _Rejected(Reason.BAD_VALUE)
    return value


def _kind_field(signal: Mapping[str, Any]) -> str:
    """PROPOSAL: `kind` din catalogul fix ProposalKind; textul liber este respins."""
    value = signal.get("kind")
    if not isinstance(value, str) or value not in _PROPOSAL_KINDS:
        raise _Rejected(Reason.BAD_VALUE)
    return value


def _datetime_field(signal: Mapping[str, Any], name: str) -> datetime:
    value = signal.get(name)
    if isinstance(value, str):
        try:
            value = datetime.fromisoformat(value)
        except ValueError:
            raise _Rejected(Reason.BAD_VALUE) from None
    if not isinstance(value, datetime):
        raise _Rejected(Reason.BAD_VALUE)
    return value if value.tzinfo is not None else value.replace(tzinfo=timezone.utc)
