package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Cererile și răspunsurile REST: oglinda backend/app/contracts.py, secțiunea „API”.
 * Serverul respinge câmpurile necunoscute (extra="forbid"), deci cererile au exact câmpurile de acolo.
 * Cererile își verifică limitele în `init` (aceleași ca Field(...) din Python): construirea unei cereri
 * greșite aruncă IllegalArgumentException înainte să plece ceva în rețea.
 */

/** Corpul `{}` pentru rutele care nu primesc nimic (accept, close, invites/{code}/accept). */
@Serializable
class EmptyRequest

@Serializable
data class HealthResponse(val status: String = "ok")

@Serializable
data class PersonRef(
    val id: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class MemberOut(
    val id: String,
    @SerialName("display_name") val displayName: String,
    val role: Role,
    @SerialName("is_minor") val isMinor: Boolean,
    /** false doar la un copil care nu e pe niciun telefon: nu are cum să fie sunat. */
    @SerialName("has_phone") val hasPhone: Boolean = true,
)

@Serializable
data class FamilyOut(
    val id: String,
    val name: String,
)

@Serializable
data class AcceptResponse(
    @SerialName("device_token") val deviceToken: String,
    val member: MemberOut,
    val family: FamilyOut,
    val helpers: List<PersonRef>,
    val supported: List<PersonRef>,
)

@Serializable
data class CreateFamilyRequest(
    @SerialName("family_name") val familyName: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("time_zone") val timeZone: String = "Europe/Bucharest",
) {
    init {
        require(familyName.length in 1..NAME_MAX_LENGTH) { "family_name: 1–$NAME_MAX_LENGTH caractere" }
        require(displayName.length in 1..NAME_MAX_LENGTH) { "display_name: 1–$NAME_MAX_LENGTH caractere" }
        require(timeZone.length <= TIME_ZONE_MAX_LENGTH) { "time_zone: cel mult $TIME_ZONE_MAX_LENGTH caractere" }
    }
}

@Serializable
data class CreateInviteRequest(
    val role: Role,
    @SerialName("display_name") val displayName: String,
) {
    init {
        require(displayName.length in 1..NAME_MAX_LENGTH) { "display_name: 1–$NAME_MAX_LENGTH caractere" }
    }
}

@Serializable
data class InviteOut(
    val code: String,
    val role: Role,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class PushTokenRequest(
    @SerialName("push_token") val pushToken: String,
) {
    init {
        require(pushToken.length in 1..PUSH_TOKEN_MAX_LENGTH) { "push_token: 1–$PUSH_TOKEN_MAX_LENGTH caractere" }
    }
}

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class ConsentOut(
    val id: String,
    @SerialName("recipient_id") val recipientId: String,
    @SerialName("recipient_name") val recipientName: String,
    @SerialName("signal_type") val signalType: SignalType,
    @SerialName("auto_send") val autoSend: Boolean,
    val version: Int,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
)

@Serializable
data class ConsentUpdate(
    @SerialName("grant_id") val grantId: String,
    @SerialName("auto_send") val autoSend: Boolean? = null,
    val revoked: Boolean? = null,
)

/** `POST /me/consents`: acordul meu pentru un om de sprijin activ (titularul sunt eu). */
@Serializable
data class ConsentCreate(
    @SerialName("recipient_id") val recipientId: String,
    @SerialName("auto_send") val autoSend: Boolean,
    @SerialName("signal_type") val signalType: SignalType = SignalType.HELP_REQUEST,
) {
    init {
        require(recipientId.length in 1..MEMBER_ID_MAX_LENGTH) { "recipient_id: 1–$MEMBER_ID_MAX_LENGTH caractere" }
        require(signalType == SignalType.HELP_REQUEST || signalType == SignalType.ALL_GOOD) {
            "signal_type: doar HELP_REQUEST sau ALL_GOOD"
        }
        require(signalType != SignalType.ALL_GOOD || autoSend) { "ALL_GOOD pleacă automat: auto_send=true" }
    }
}

@Serializable
data class FamilyDetail(
    val id: String,
    val name: String,
    @SerialName("time_zone") val timeZone: String,
)

/**
 * `GET /me/family`: doar familia mea; `helpers`/`supported` ca la `accept`, din legăturile active.
 * În JSON, fiecare om de sprijin are în plus `local_time` și `quiet_now` ([helperTimes]); [helpers]
 * rămâne lista simplă, ca înainte.
 */
@Serializable
data class MyFamilyResponse(
    val family: FamilyDetail,
    val members: List<MemberOut>,
    @SerialName("helpers") val helperTimes: List<HelperRef> = emptyList(),
    val supported: List<PersonRef> = emptyList(),
) {
    val helpers: List<PersonRef> get() = helperTimes.map { it.toPersonRef() }
}

/** `PUT /me/helpers`: oamenii mei de sprijin, în ordinea priorității (primul e anunțat primul). */
@Serializable
data class HelpersUpdate(
    @SerialName("helper_ids") val helperIds: List<String>,
) {
    init {
        require(helperIds.size <= MAX_HELPERS) { "helper_ids: cel mult $MAX_HELPERS" }
        require(helperIds.all { it.length in 1..MEMBER_ID_MAX_LENGTH }) { "helper_ids: id-uri invalide" }
    }
}

@Serializable
data class JournalEntryOut(
    val id: String,
    @SerialName("signal_type") val signalType: SignalType,
    @SerialName("recipient_name") val recipientName: String? = null,
    val fields: List<String>,
    @SerialName("grant_version") val grantVersion: Int? = null,
    val decision: GateDecision,
    val reason: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class CheckRequest(
    val text: String,
    val sender: String? = null,
    val source: CheckSource = CheckSource.SHARE_TEXT,
) {
    init {
        require(text.length in 1..CHECK_TEXT_MAX_LENGTH) { "text: 1–$CHECK_TEXT_MAX_LENGTH caractere" }
        require(sender == null || sender.length <= CHECK_SENDER_MAX_LENGTH) {
            "sender: cel mult $CHECK_SENDER_MAX_LENGTH caractere"
        }
    }
}

@Serializable
data class CheckResponse(
    @SerialName("check_id") val checkId: String,
    val risk: Risk,
    val patterns: List<Pattern>,
    val headline: String,
    val detail: String,
    @SerialName("button_label") val buttonLabel: String,
)

@Serializable
data class HelpRequest(
    @SerialName("request_id") val requestId: String,
    val kind: HelpKind,
    val situation: Situation? = null,
) {
    init {
        require(isValidRequestId(requestId)) { "request_id nu respectă $REQUEST_ID_PATTERN" }
    }
}

@Serializable
data class HelpResponse(
    @SerialName("incident_id") val incidentId: String? = null,
    val state: IncidentState? = null,
    @SerialName("delivery_status") val deliveryStatus: DeliveryStatus? = null,
    val decision: GateDecision,
)

@Serializable
data class IncidentOut(
    @SerialName("incident_id") val incidentId: String,
    // nullabil pe telefon, ca un server mai vechi să nu strice citirea
    @SerialName("subject_id") val subjectId: String? = null,
    val state: IncidentState,
    val situation: Situation? = null,
    val urgency: Urgency,
    @SerialName("subject_name") val subjectName: String,
    @SerialName("helper_name") val helperName: String? = null,
    @SerialName("delivery_status") val deliveryStatus: DeliveryStatus? = null,
)

@Serializable
data class InboxItem(
    val kind: SignalType,
    @SerialName("incident_id") val incidentId: String? = null,
    @SerialName("subject_id") val subjectId: String,
    @SerialName("subject_name") val subjectName: String,
    val situation: Situation? = null,
    val urgency: Urgency? = null,
    val active: Boolean? = null,
    val state: IncidentState? = null,
    @SerialName("created_at") val createdAt: String,
    // PROPOSAL și ALL_GOOD (fără incident): semnalul, propunerea din catalog, numerele rezumatului
    @SerialName("signal_id") val signalId: String? = null,
    @SerialName("proposal_kind") val proposalKind: ProposalKind? = null,
    @SerialName("period_days") val periodDays: Int? = null,
    @SerialName("messages_checked") val messagesChecked: Int? = null,
    val warnings: Int? = null,
    @SerialName("help_requests") val helpRequests: Int? = null,
)

@Serializable
data class StateResponse(val state: IncidentState)

@Serializable
data class ShieldListEntry(
    val domain: String,
    val category: Category,
)

@Serializable
data class ShieldListsResponse(
    val version: Int,
    val add: List<ShieldListEntry>,
    val remove: List<String>,
)

@Serializable
data class ClassifyRequest(val domain: String) {
    init {
        require(isValidDomain(domain)) { "domain invalid (vezi DOMAIN_PATTERN)" }
    }
}

@Serializable
data class ClassifyResponse(
    val domain: String,
    val action: ShieldAction,
    val category: Category,
    val source: VerdictSource? = null,
)

@Serializable
data class AppealRequest(
    val domain: String,
    val reason: String = "",
) {
    init {
        require(isValidDomain(domain)) { "domain invalid (vezi DOMAIN_PATTERN)" }
        require(reason.length <= APPEAL_REASON_MAX_LENGTH) { "reason: cel mult $APPEAL_REASON_MAX_LENGTH caractere" }
    }
}

@Serializable
data class AppealResponse(@SerialName("appeal_id") val appealId: String)

@Serializable
data class ShieldStatusRequest(val active: Boolean)

@Serializable
data class DecisionResponse(val decision: GateDecision)
