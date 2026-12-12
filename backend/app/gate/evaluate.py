"""Poarta de consimțământ: regulile 1–10 din ARCHITECTURE, ca funcție pură.

Fără model, fără rețea, fără bază de date (regulile 2 și 10): primește semnalul, contextul
încărcat dinainte și ora, și întoarce decizia. Ordinea verificărilor:

  0. `type` cunoscut (altfel nu se știe ce reguli se aplică)          → MISSING_FIELD / UNKNOWN_TYPE
  1. HELP_REQUEST: consimțământ activ pentru titular, destinatar, tip  → NO_CONSENT / REVOKED / EXPIRED
     (câmpurile de care are nevoie regula: subject_id, grant_id, grant_version → MISSING_FIELD / BAD_VALUE)
  2. doar câmpurile din lista închisă, cu tipurile lor                 → EXTRA_FIELD / MISSING_FIELD / BAD_VALUE
  3. `situation` din catalog                                           → BAD_SITUATION
  4. HELP_NOW: toți oamenii de sprijin activi, fără alt consimțământ   → NO_RECIPIENT
     (HELP_REQUEST: destinatarul consimțământului trebuie să fie om de sprijin activ → NO_RECIPIENT)
  5. SHIELD_STATUS: doar despre un minor, către adulții familiei       → NO_CONSENT / NO_RECIPIENT
  6. HELP_REQUEST automat: doar cu `auto_send`                         → NOT_AUTO_SEND
  7. nimic despre un adult fără regula lui: HELP_NOW automat           → NOT_AUTO_SEND
  8. jurnalul (în submit.py), 9. accesul la citire (family/access.py), 10. această funcție e pură.
"""

from __future__ import annotations

import re
from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

from app.contracts import SIGNAL_FIELDS, GateDecision, Situation, SignalType, Urgency
from app.family.records import SignalRecord
from app.gate.context import GateContext, GrantInfo, MemberInfo
from app.gate.result import Reason

# Ordinea în care apar numele câmpurilor în jurnal.
FIELD_ORDER: tuple[str, ...] = (
    "signal_id", "type", "subject_id", "situation", "urgency",
    "grant_id", "grant_version", "active", "created_at",
)
KNOWN_FIELDS: frozenset[str] = frozenset().union(*SIGNAL_FIELDS.values())
_ID = re.compile(r"[A-Za-z0-9_-]{1,80}")
_SITUATIONS = frozenset(item.value for item in Situation)
_URGENCIES = frozenset(item.value for item in Urgency)
_TYPES = frozenset(item.value for item in SignalType)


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


def evaluate(signal: Mapping[str, Any], ctx: GateContext, now: datetime, *, auto: bool = False) -> Evaluation:
    """ALLOW sau REJECT, cu motivul; `auto=True` pentru un semnal pornit fără apăsarea omului."""
    if not isinstance(signal, Mapping):
        return Evaluation(GateDecision.REJECT, Reason.BAD_VALUE.value, "", None, None, ())
    signal_id = safe_id(signal.get("signal_id"))
    signal_type = _known_type(signal.get("type"))
    subject = _known_subject(signal.get("subject_id"), ctx)
    fields = tuple(name for name in FIELD_ORDER if name in signal)
    try:
        record, recipients, grant = _apply_rules(signal, ctx, now, auto)
    except _Rejected as rejected:
        grant = rejected.grant
        return Evaluation(
            decision=GateDecision.REJECT,
            reason=rejected.reason.value,
            signal_id=signal_id,
            signal_type=signal_type,
            subject_id=subject.id if subject else None,
            fields=fields,
            recipients=(grant.recipient_id,) if grant else (),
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


def _apply_rules(
    signal: Mapping[str, Any], ctx: GateContext, now: datetime, auto: bool
) -> tuple[SignalRecord, tuple[str, ...], GrantInfo | None]:
    signal_type = _rule0_type(signal)
    grant = _rule1_consent(signal, ctx, now) if signal_type is SignalType.HELP_REQUEST else None
    record = _rule2_fields(signal, signal_type, grant)
    _rule3_situation(signal, signal_type, grant)
    subject = _known_subject(record.subject_id, ctx)
    recipients = _rules4_5_recipients(signal_type, subject, ctx, grant)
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
    signal_type: SignalType, subject: MemberInfo | None, ctx: GateContext, grant: GrantInfo | None
) -> tuple[str, ...]:
    if signal_type is SignalType.HELP_REQUEST:
        if grant is None or subject is None or grant.recipient_id not in ctx.helpers:
            raise _Rejected(Reason.NO_RECIPIENT, grant)
        return (grant.recipient_id,)
    if signal_type is SignalType.HELP_NOW:
        # Regula 4: către toți oamenii de sprijin activi, fără alt consimțământ.
        if subject is None or not ctx.helpers:
            raise _Rejected(Reason.NO_RECIPIENT)
        return ctx.helpers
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


def _int_field(signal: Mapping[str, Any], name: str) -> int:
    if name not in signal:
        raise _Rejected(Reason.MISSING_FIELD)
    value = signal[name]
    if isinstance(value, bool) or not isinstance(value, int):
        raise _Rejected(Reason.BAD_VALUE)
    return value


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
