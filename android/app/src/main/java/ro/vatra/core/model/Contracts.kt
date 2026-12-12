package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/*
 * Contractele comune Vatra: oglinda EXACTĂ a backend/app/contracts.py (00-MASTER §3).
 * Aceleași nume JSON (snake_case) și aceleași valori de enum. Înghețate: o schimbare trece printr-un
 * PR al benzii A (contracts.py) și al benzii C (aceste fișiere), în același val.
 *
 * Oglinda e împărțită în trei fișiere din același pachet (regula de sub 400 de linii):
 *  - Contracts.kt     enumerări, constante, zona privată, semnalele
 *  - ContractsApi.kt  cererile și răspunsurile REST
 *  - ContractsWs.kt   mesajele WebSocket /v1/companion/call
 *
 * Datele calendaristice (datetime în Python) circulă ca String ISO-8601, așa cum le trimite serverul.
 */

// ------------------------------------------------------------------ enumerări
// `wire` este valoarea din JSON (identică cu @SerialName); utilă pentru Room, loguri și query.

@Serializable
enum class EventType(val wire: String) {
    @SerialName("CALL_STARTED") CALL_STARTED("CALL_STARTED"),
    @SerialName("CALL_SEGMENT") CALL_SEGMENT("CALL_SEGMENT"),
    @SerialName("CALL_ENDED") CALL_ENDED("CALL_ENDED"),
    @SerialName("MESSAGE_SHARED") MESSAGE_SHARED("MESSAGE_SHARED"),
    @SerialName("APP_FOREGROUND") APP_FOREGROUND("APP_FOREGROUND"),
    @SerialName("DOMAIN_REQUEST") DOMAIN_REQUEST("DOMAIN_REQUEST"),
    @SerialName("HELP_NOW") HELP_NOW("HELP_NOW"),
    @SerialName("CORRECTION") CORRECTION("CORRECTION"),
}

@Serializable
enum class Pattern(val wire: String) {
    @SerialName("bank_impersonation") BANK_IMPERSONATION("bank_impersonation"),
    @SerialName("safe_account") SAFE_ACCOUNT("safe_account"),
    @SerialName("code_request") CODE_REQUEST("code_request"),
    @SerialName("remote_access") REMOTE_ACCESS("remote_access"),
    @SerialName("relative_in_trouble") RELATIVE_IN_TROUBLE("relative_in_trouble"),
    @SerialName("changed_number") CHANGED_NUMBER("changed_number"),
    @SerialName("urgent_money") URGENT_MONEY("urgent_money"),
    @SerialName("courier_fee") COURIER_FEE("courier_fee"),
    @SerialName("phishing_link") PHISHING_LINK("phishing_link"),
    @SerialName("prize") PRIZE("prize"),
    @SerialName("none") NONE("none"),
}

@Serializable
enum class Category(val wire: String) {
    @SerialName("gambling") GAMBLING("gambling"),
    @SerialName("adult") ADULT("adult"),
    @SerialName("drugs") DRUGS("drugs"),
    @SerialName("weapons") WEAPONS("weapons"),
    @SerialName("self_harm") SELF_HARM("self_harm"),
    @SerialName("violence") VIOLENCE("violence"),
    @SerialName("none") NONE("none"),
}

@Serializable
enum class Risk(val wire: String) {
    @SerialName("none") NONE("none"),
    @SerialName("medium") MEDIUM("medium"),
    @SerialName("high") HIGH("high"),
}

@Serializable
enum class SignalType(val wire: String) {
    @SerialName("HELP_REQUEST") HELP_REQUEST("HELP_REQUEST"),
    @SerialName("HELP_NOW") HELP_NOW("HELP_NOW"),
    @SerialName("SHIELD_STATUS") SHIELD_STATUS("SHIELD_STATUS"),
    @SerialName("PROPOSAL") PROPOSAL("PROPOSAL"),     // „aș vrea să vorbim”, apăsat de om
    @SerialName("ALL_GOOD") ALL_GOOD("ALL_GOOD"),     // rezumatul săptămânal, doar numere
}

/** Catalogul fix al propunerilor (PROPOSAL): nu poate transporta text liber. */
@Serializable
enum class ProposalKind(val wire: String) {
    @SerialName("CALL_ME") CALL_ME("CALL_ME"),
}

@Serializable
enum class Situation(val wire: String) {
    @SerialName("POSSIBLE_BANK_FRAUD") POSSIBLE_BANK_FRAUD("POSSIBLE_BANK_FRAUD"),
    @SerialName("POSSIBLE_IMPERSONATION") POSSIBLE_IMPERSONATION("POSSIBLE_IMPERSONATION"),
    @SerialName("SUSPICIOUS_MESSAGE") SUSPICIOUS_MESSAGE("SUSPICIOUS_MESSAGE"),
    @SerialName("ASKED_FOR_OPINION") ASKED_FOR_OPINION("ASKED_FOR_OPINION"),
    @SerialName("URGENT") URGENT("URGENT"),
}

@Serializable
enum class Urgency(val wire: String) {
    @SerialName("medium") MEDIUM("medium"),
    @SerialName("high") HIGH("high"),
}

@Serializable
enum class Role(val wire: String) {
    @SerialName("ELDER") ELDER("ELDER"),
    @SerialName("MINOR") MINOR("MINOR"),
    @SerialName("ADULT") ADULT("ADULT"),
}

@Serializable
enum class IncidentState(val wire: String) {
    @SerialName("HELP_REQUESTED") HELP_REQUESTED("HELP_REQUESTED"),
    @SerialName("ACCEPTED") ACCEPTED("ACCEPTED"),
    @SerialName("CLOSED") CLOSED("CLOSED"),
}

@Serializable
enum class DeliveryStatus(val wire: String) {
    @SerialName("PENDING") PENDING("PENDING"),
    @SerialName("SENT") SENT("SENT"),
    @SerialName("DELIVERED") DELIVERED("DELIVERED"),
    @SerialName("ACKNOWLEDGED") ACKNOWLEDGED("ACKNOWLEDGED"),
    @SerialName("FAILED") FAILED("FAILED"),
}

@Serializable
enum class VerdictSource(val wire: String) {
    @SerialName("LIST") LIST("LIST"),
    @SerialName("AI") AI("AI"),
    @SerialName("REVIEW") REVIEW("REVIEW"),
}

@Serializable
enum class ShieldAction(val wire: String) {
    @SerialName("ALLOW") ALLOW("ALLOW"),
    @SerialName("BLOCK") BLOCK("BLOCK"),
    @SerialName("WARN") WARN("WARN"),
}

@Serializable
enum class GateDecision(val wire: String) {
    @SerialName("ALLOW") ALLOW("ALLOW"),
    @SerialName("REJECT") REJECT("REJECT"),
}

@Serializable
enum class HelpKind(val wire: String) {
    @SerialName("HELP_NOW") HELP_NOW("HELP_NOW"),
    @SerialName("HELP_REQUEST") HELP_REQUEST("HELP_REQUEST"),
}

@Serializable
enum class CheckSource(val wire: String) {
    @SerialName("share_text") SHARE_TEXT("share_text"),
    @SerialName("share_image") SHARE_IMAGE("share_image"),
}

// Planul comun și „a ajutat?” (coloana „Țintă”); modelele sunt în PlanContracts.kt.

/** Catalog fix de angajamente între doi membri: fără text liber (ca `situation`). */
@Serializable
enum class PlanKind(val wire: String) {
    @SerialName("CALL_BEFORE_PAYING") CALL_BEFORE_PAYING("CALL_BEFORE_PAYING"),
    @SerialName("WEEKLY_CALL") WEEKLY_CALL("WEEKLY_CALL"),
    @SerialName("CHECK_TOGETHER") CHECK_TOGETHER("CHECK_TOGETHER"),
    @SerialName("SHIELD_TALK") SHIELD_TALK("SHIELD_TALK"),
}

@Serializable
enum class PlanState(val wire: String) {
    @SerialName("PROPOSED") PROPOSED("PROPOSED"),
    @SerialName("ACTIVE") ACTIVE("ACTIVE"),
    @SerialName("ENDED") ENDED("ENDED"),
}

@Serializable
enum class PlanAnswer(val wire: String) {
    @SerialName("HELPED") HELPED("HELPED"),
    @SerialName("NOT_REALLY") NOT_REALLY("NOT_REALLY"),
    @SerialName("SKIPPED") SKIPPED("SKIPPED"),
}

// ------------------------------------------------- semnalul: listă închisă

val SIGNAL_FIELDS: Map<SignalType, Set<String>> = mapOf(
    SignalType.HELP_REQUEST to setOf(
        "signal_id", "type", "subject_id", "situation", "urgency",
        "grant_id", "grant_version", "created_at",
    ),
    SignalType.HELP_NOW to setOf("signal_id", "type", "subject_id", "urgency", "created_at"),
    SignalType.SHIELD_STATUS to setOf("signal_id", "type", "subject_id", "active", "created_at"),
    SignalType.PROPOSAL to setOf("signal_id", "type", "subject_id", "kind", "created_at"),
    SignalType.ALL_GOOD to setOf(
        "signal_id", "type", "subject_id", "period_days", "messages_checked",
        "warnings", "help_requests", "created_at",
    ),
)

/** Categoriile blocate mereu la minori (scutul); restul sunt în afara hackathonului. */
val MINOR_BLOCKED_CATEGORIES: Set<Category> = setOf(Category.GAMBLING, Category.ADULT)

const val REQUEST_ID_PATTERN = """^[A-Za-z0-9_-]{8,64}$"""
const val DOMAIN_PATTERN = """^([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$"""
const val DOMAIN_MAX_LENGTH = 253

val REQUEST_ID_REGEX = Regex(REQUEST_ID_PATTERN)
val DOMAIN_REGEX = Regex(DOMAIN_PATTERN)

// Limitele câmpurilor din cereri (Field(...) din contracts.py).
const val NAME_MAX_LENGTH = 100
const val TIME_ZONE_MAX_LENGTH = 64
const val PUSH_TOKEN_MAX_LENGTH = 4096
const val CHECK_TEXT_MAX_LENGTH = 5000
const val CHECK_SENDER_MAX_LENGTH = 200
const val APPEAL_REASON_MAX_LENGTH = 500
const val MEMBER_ID_MAX_LENGTH = 80

/** Câți oameni de sprijin își poate alege cineva (`PUT /me/helpers`); ordinea = cine e anunțat primul. */
const val MAX_HELPERS = 5

fun isValidRequestId(value: String): Boolean = REQUEST_ID_REGEX.matches(value)

fun isValidDomain(value: String): Boolean =
    value.length <= DOMAIN_MAX_LENGTH && DOMAIN_REGEX.matches(value)

// --------------------------------------------- zona privată (nu se salvează)
// Oglindite pentru completitudine; telefonul nu le trimite ca atare (trimite sunet/text pe rutele lor).

@Serializable
data class Event(
    @SerialName("event_id") val eventId: String,
    @SerialName("subject_id") val subjectId: String,
    @SerialName("occurred_at") val occurredAt: String,
    val type: EventType,
    val source: String,
    val payload: JsonObject,
    /** "full" sau "partial". */
    val coverage: String = "full",
    /** Mereu "private". */
    val visibility: String = "private",
)

@Serializable
data class Finding(
    @SerialName("finding_id") val findingId: String,
    @SerialName("source_event_ids") val sourceEventIds: List<String>,
    val agent: String,
    val pattern: Pattern,
    /** Între 0.0 și 1.0. */
    val confidence: Double,
    val evidence: String,
    /** "received" sau "sent". */
    val direction: String = "received",
    @SerialName("needs_context") val needsContext: Boolean = false,
)

// ------------------------------------------- semnalele (zona familiei)
// Semnalele se construiesc pe server; telefonul le vede doar ca InboxItem/JournalEntryOut.

@Serializable
data class HelpRequestSignal(
    @SerialName("signal_id") val signalId: String,
    val type: SignalType = SignalType.HELP_REQUEST,
    @SerialName("subject_id") val subjectId: String,
    val situation: Situation,
    val urgency: Urgency,
    @SerialName("grant_id") val grantId: String,
    @SerialName("grant_version") val grantVersion: Int,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class HelpNowSignal(
    @SerialName("signal_id") val signalId: String,
    val type: SignalType = SignalType.HELP_NOW,
    @SerialName("subject_id") val subjectId: String,
    val urgency: Urgency,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class ShieldStatusSignal(
    @SerialName("signal_id") val signalId: String,
    val type: SignalType = SignalType.SHIELD_STATUS,
    @SerialName("subject_id") val subjectId: String,
    val active: Boolean,
    @SerialName("created_at") val createdAt: String,
)
