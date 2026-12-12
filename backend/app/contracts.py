"""Contractele comune Vatra (docs/plans/00-MASTER.md, §3).

Înghețate: o schimbare trece printr-un PR al benzii A (aici) și al benzii C
(android/.../core/model/Contracts.kt), în același val.
"""

from __future__ import annotations

from datetime import datetime
from enum import StrEnum
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field

# ---------------------------------------------------------------- enumerări


class EventType(StrEnum):
    CALL_STARTED = "CALL_STARTED"
    CALL_SEGMENT = "CALL_SEGMENT"
    CALL_ENDED = "CALL_ENDED"
    MESSAGE_SHARED = "MESSAGE_SHARED"
    APP_FOREGROUND = "APP_FOREGROUND"
    DOMAIN_REQUEST = "DOMAIN_REQUEST"
    HELP_NOW = "HELP_NOW"
    CORRECTION = "CORRECTION"


class Pattern(StrEnum):
    BANK_IMPERSONATION = "bank_impersonation"
    SAFE_ACCOUNT = "safe_account"
    CODE_REQUEST = "code_request"
    REMOTE_ACCESS = "remote_access"
    RELATIVE_IN_TROUBLE = "relative_in_trouble"
    CHANGED_NUMBER = "changed_number"
    URGENT_MONEY = "urgent_money"
    COURIER_FEE = "courier_fee"
    PHISHING_LINK = "phishing_link"
    PRIZE = "prize"
    NONE = "none"


class Category(StrEnum):
    GAMBLING = "gambling"
    ADULT = "adult"
    DRUGS = "drugs"
    WEAPONS = "weapons"
    SELF_HARM = "self_harm"
    VIOLENCE = "violence"
    NONE = "none"


class Risk(StrEnum):
    NONE = "none"
    MEDIUM = "medium"
    HIGH = "high"


class SignalType(StrEnum):
    HELP_REQUEST = "HELP_REQUEST"
    HELP_NOW = "HELP_NOW"
    SHIELD_STATUS = "SHIELD_STATUS"
    PROPOSAL = "PROPOSAL"      # „aș vrea să vorbim”, apăsat de om (coloana Țintă)
    ALL_GOOD = "ALL_GOOD"      # rezumatul săptămânal, doar numere (coloana Țintă)


class ProposalKind(StrEnum):
    """Catalogul fix al propunerilor: nu poate transporta text liber."""

    CALL_ME = "CALL_ME"  # „aș vrea să vorbim”


class Situation(StrEnum):
    POSSIBLE_BANK_FRAUD = "POSSIBLE_BANK_FRAUD"
    POSSIBLE_IMPERSONATION = "POSSIBLE_IMPERSONATION"
    SUSPICIOUS_MESSAGE = "SUSPICIOUS_MESSAGE"
    ASKED_FOR_OPINION = "ASKED_FOR_OPINION"
    URGENT = "URGENT"


class Urgency(StrEnum):
    MEDIUM = "medium"
    HIGH = "high"


class Role(StrEnum):
    ELDER = "ELDER"
    MINOR = "MINOR"
    ADULT = "ADULT"


class IncidentState(StrEnum):
    HELP_REQUESTED = "HELP_REQUESTED"
    ACCEPTED = "ACCEPTED"
    CLOSED = "CLOSED"


class DeliveryStatus(StrEnum):
    PENDING = "PENDING"
    SENT = "SENT"
    DELIVERED = "DELIVERED"
    ACKNOWLEDGED = "ACKNOWLEDGED"
    FAILED = "FAILED"


class VerdictSource(StrEnum):
    LIST = "LIST"
    AI = "AI"
    REVIEW = "REVIEW"


class ShieldAction(StrEnum):
    ALLOW = "ALLOW"
    BLOCK = "BLOCK"
    WARN = "WARN"


class GateDecision(StrEnum):
    ALLOW = "ALLOW"
    REJECT = "REJECT"


class HelpKind(StrEnum):
    HELP_NOW = "HELP_NOW"
    HELP_REQUEST = "HELP_REQUEST"


class CheckSource(StrEnum):
    SHARE_TEXT = "share_text"
    SHARE_IMAGE = "share_image"


# Planul comun și „a ajutat?” (coloana „Țintă”); modelele sunt în contracts_plans.py.
class PlanKind(StrEnum):
    """Catalog fix de angajamente între doi membri: fără text liber (ca `situation`)."""

    CALL_BEFORE_PAYING = "CALL_BEFORE_PAYING"
    WEEKLY_CALL = "WEEKLY_CALL"
    CHECK_TOGETHER = "CHECK_TOGETHER"
    SHIELD_TALK = "SHIELD_TALK"


class PlanState(StrEnum):
    PROPOSED = "PROPOSED"
    ACTIVE = "ACTIVE"
    ENDED = "ENDED"


class PlanAnswer(StrEnum):
    HELPED = "HELPED"
    NOT_REALLY = "NOT_REALLY"
    SKIPPED = "SKIPPED"


# ------------------------------------------------- semnalul: listă închisă

SIGNAL_FIELDS: dict[SignalType, frozenset[str]] = {
    SignalType.HELP_REQUEST: frozenset(
        {"signal_id", "type", "subject_id", "situation", "urgency",
         "grant_id", "grant_version", "created_at"}
    ),
    SignalType.HELP_NOW: frozenset(
        {"signal_id", "type", "subject_id", "urgency", "created_at"}
    ),
    SignalType.SHIELD_STATUS: frozenset(
        {"signal_id", "type", "subject_id", "active", "created_at"}
    ),
    SignalType.PROPOSAL: frozenset(
        {"signal_id", "type", "subject_id", "kind", "created_at"}
    ),
    SignalType.ALL_GOOD: frozenset(
        {"signal_id", "type", "subject_id", "period_days", "messages_checked",
         "warnings", "help_requests", "created_at"}
    ),
}

# Categoriile blocate mereu la minori (scutul); restul sunt în afara hackathonului.
MINOR_BLOCKED_CATEGORIES: frozenset[Category] = frozenset({Category.GAMBLING, Category.ADULT})

REQUEST_ID_PATTERN = r"^[A-Za-z0-9_-]{8,64}$"
DOMAIN_PATTERN = r"^([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$"
DOMAIN_MAX_LENGTH = 253
# Câți oameni de sprijin își poate alege cineva (PUT /me/helpers); ordinea = cine e anunțat primul.
MAX_HELPERS = 5
MEMBER_ID_MAX_LENGTH = 80


class Model(BaseModel):
    """Bază comună: câmpurile necunoscute sunt respinse."""

    model_config = ConfigDict(extra="forbid")


# --------------------------------------------- zona privată (nu se salvează)


class Event(Model):
    event_id: str
    subject_id: str
    occurred_at: datetime
    type: EventType
    source: str
    payload: dict
    coverage: Literal["full", "partial"] = "full"
    visibility: Literal["private"] = "private"


class Finding(Model):
    finding_id: str
    source_event_ids: list[str]
    agent: str
    pattern: Pattern
    confidence: float = Field(ge=0.0, le=1.0)
    evidence: str
    direction: Literal["received", "sent"] = "received"
    needs_context: bool = False


# ------------------------------------------- semnalele (zona familiei)


class HelpRequestSignal(Model):
    signal_id: str
    type: Literal[SignalType.HELP_REQUEST]
    subject_id: str
    situation: Situation
    urgency: Urgency
    grant_id: str
    grant_version: int
    created_at: datetime


class HelpNowSignal(Model):
    signal_id: str
    type: Literal[SignalType.HELP_NOW]
    subject_id: str
    urgency: Urgency
    created_at: datetime


class ShieldStatusSignal(Model):
    signal_id: str
    type: Literal[SignalType.SHIELD_STATUS]
    subject_id: str
    active: bool
    created_at: datetime


# ------------------------------------------------------------------- API


class HealthResponse(Model):
    status: Literal["ok"] = "ok"


class PersonRef(Model):
    id: str
    display_name: str


class MemberOut(Model):
    id: str
    display_name: str
    role: Role
    is_minor: bool
    has_phone: bool = True       # False doar la un copil care nu e pe niciun telefon: nu are cum să fie sunat


class FamilyOut(Model):
    id: str
    name: str


class AcceptResponse(Model):
    device_token: str
    member: MemberOut
    family: FamilyOut
    helpers: list[PersonRef]
    supported: list[PersonRef]


class CreateFamilyRequest(Model):
    family_name: str = Field(min_length=1, max_length=100)
    display_name: str = Field(min_length=1, max_length=100)
    time_zone: str = Field(default="Europe/Bucharest", max_length=64)


class CreateInviteRequest(Model):
    role: Role
    display_name: str = Field(min_length=1, max_length=100)


class InviteOut(Model):
    code: str
    role: Role
    display_name: str


class PushTokenRequest(Model):
    push_token: str = Field(min_length=1, max_length=4096)


class OkResponse(Model):
    ok: bool = True


class ConsentOut(Model):
    id: str
    recipient_id: str
    recipient_name: str
    signal_type: SignalType
    auto_send: bool
    version: int
    expires_at: datetime | None = None
    revoked_at: datetime | None = None


class ConsentUpdate(Model):
    grant_id: str
    auto_send: bool | None = None
    revoked: bool | None = None


class ConsentCreate(Model):
    """`POST /me/consents`: acordul meu pentru un om de sprijin activ (titularul sunt eu).

    ALL_GOOD (rezumatul săptămânal) pleacă automat, deci cere `auto_send=true`; un minor nu îl poate da.
    """

    recipient_id: str = Field(min_length=1, max_length=MEMBER_ID_MAX_LENGTH)
    signal_type: Literal[SignalType.HELP_REQUEST, SignalType.ALL_GOOD]
    auto_send: bool


class FamilyDetail(Model):
    id: str
    name: str
    time_zone: str


class MyFamilyResponse(Model):
    """`GET /me/family`: doar familia mea; `helpers`/`supported` ca la `accept`, din legăturile active."""

    family: FamilyDetail
    members: list[MemberOut]
    helpers: list[PersonRef]
    supported: list[PersonRef]


class HelpersUpdate(Model):
    """`PUT /me/helpers`: oamenii mei de sprijin, în ordinea priorității (primul e anunțat primul)."""

    helper_ids: list[Annotated[str, Field(min_length=1, max_length=MEMBER_ID_MAX_LENGTH)]] = Field(
        max_length=MAX_HELPERS
    )


class JournalEntryOut(Model):
    id: str
    signal_type: SignalType
    recipient_name: str | None = None
    fields: list[str]
    grant_version: int | None = None
    decision: GateDecision
    reason: str | None = None
    created_at: datetime


class CheckRequest(Model):
    text: str = Field(min_length=1, max_length=5000)
    sender: str | None = Field(default=None, max_length=200)
    source: CheckSource = CheckSource.SHARE_TEXT


class CheckResponse(Model):
    check_id: str
    risk: Risk
    patterns: list[Pattern]
    headline: str
    detail: str
    button_label: str


class HelpRequest(Model):
    request_id: str = Field(pattern=REQUEST_ID_PATTERN)
    kind: HelpKind
    situation: Situation | None = None


class HelpResponse(Model):
    incident_id: str | None = None
    state: IncidentState | None = None
    delivery_status: DeliveryStatus | None = None
    decision: GateDecision


class IncidentOut(Model):
    incident_id: str
    subject_id: str
    state: IncidentState
    situation: Situation | None = None
    urgency: Urgency
    subject_name: str
    helper_name: str | None = None
    delivery_status: DeliveryStatus | None = None


class InboxItem(Model):
    kind: SignalType
    incident_id: str | None = None
    subject_id: str
    subject_name: str
    situation: Situation | None = None
    urgency: Urgency | None = None
    active: bool | None = None
    state: IncidentState | None = None
    created_at: datetime
    # PROPOSAL și ALL_GOOD (fără incident): semnalul, propunerea din catalog și numerele rezumatului
    signal_id: str | None = None
    proposal_kind: ProposalKind | None = None
    period_days: int | None = None
    messages_checked: int | None = None
    warnings: int | None = None
    help_requests: int | None = None


class StateResponse(Model):
    state: IncidentState


class ShieldListEntry(Model):
    domain: str
    category: Category


class ShieldListsResponse(Model):
    version: int
    add: list[ShieldListEntry]
    remove: list[str]


class ClassifyRequest(Model):
    domain: str = Field(pattern=DOMAIN_PATTERN, max_length=DOMAIN_MAX_LENGTH)


class ClassifyResponse(Model):
    domain: str
    action: ShieldAction
    category: Category
    source: VerdictSource | None = None


class AppealRequest(Model):
    domain: str = Field(pattern=DOMAIN_PATTERN, max_length=DOMAIN_MAX_LENGTH)
    reason: str = Field(default="", max_length=500)


class AppealResponse(Model):
    appeal_id: str


class ShieldStatusRequest(Model):
    active: bool


class DecisionResponse(Model):
    decision: GateDecision


# ------------------------------------------- WebSocket /v1/companion/call


class WsCallStarted(Model):
    type: Literal["call_started"] = "call_started"
    unknown_number: bool = True


class WsAppForeground(Model):
    type: Literal["app_foreground"] = "app_foreground"
    category: Literal["banking"] = "banking"


class WsCallEnded(Model):
    type: Literal["call_ended"] = "call_ended"


class WsListen(Model):
    type: Literal["listen"] = "listen"


class WsSegment(Model):
    """Acceptat doar cu STT_PROVIDER=fake."""

    type: Literal["segment"] = "segment"
    speaker: Literal["other", "elder", "unknown"] = "other"
    text: str = Field(min_length=1, max_length=1000)


class WsCorrection(Model):
    """Omul spune „Îl cunosc, nu e fraudă”: constatările de până acum ale apelului se anulează."""

    type: Literal["correction"] = "correction"


class WsWarning(Model):
    type: Literal["warning"] = "warning"
    risk: Risk
    headline: str
    detail: str
    button_label: str


class WsHelpOffer(Model):
    type: Literal["help_offer"] = "help_offer"
    situation: Situation


class WsHelpSent(Model):
    type: Literal["help_sent"] = "help_sent"
    incident_id: str
    helper_name: str | None = None
