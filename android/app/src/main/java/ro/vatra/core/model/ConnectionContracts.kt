package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Coloana „Țintă”: rezumatul săptămânal (ALL_GOOD), propunerea „aș vrea să vorbim” (PROPOSAL) și
// sugestia agentului Legătură. Oglinda lui backend/app/contracts_signals.py și contracts_connection.py.
// Enumerările noi (SignalType.PROPOSAL, SignalType.ALL_GOOD, ProposalKind) stau în Contracts.kt.

const val ALL_GOOD_PERIOD_MIN = 1
const val ALL_GOOD_PERIOD_MAX = 31
const val ALL_GOOD_COUNT_MAX = 10_000

/** `POST /companion/all-good`: contoarele locale ale perioadei încheiate. Doar numere. */
@Serializable
data class AllGoodRequest(
    @SerialName("request_id") val requestId: String,
    @SerialName("period_days") val periodDays: Int,
    @SerialName("messages_checked") val messagesChecked: Int,
    val warnings: Int,
    @SerialName("help_requests") val helpRequests: Int,
) {
    init {
        require(isValidRequestId(requestId)) { "request_id nu respectă $REQUEST_ID_PATTERN" }
        require(periodDays in ALL_GOOD_PERIOD_MIN..ALL_GOOD_PERIOD_MAX) { "period_days: 1–31" }
        listOf(messagesChecked, warnings, helpRequests).forEach {
            require(it in 0..ALL_GOOD_COUNT_MAX) { "contoarele: 0–$ALL_GOOD_COUNT_MAX" }
        }
    }
}

@Serializable
data class AllGoodResponse(val sent: Int, val rejected: Int)

/** `POST /signals/{id}/talked` („Am vorbit”). */
@Serializable
data class TalkedResponse(@SerialName("delivery_status") val deliveryStatus: DeliveryStatus)

@Serializable
enum class SuggestionState(val wire: String) {
    @SerialName("OPEN") OPEN("OPEN"),
    @SerialName("DONE") DONE("DONE"),
    @SerialName("DISMISSED") DISMISSED("DISMISSED"),
}

/** Sugestia Legăturii: doar cine; textul de pe ecran e un șablon fix din aplicație. */
@Serializable
data class SuggestionOut(
    @SerialName("suggestion_id") val suggestionId: String,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("candidate_name") val candidateName: String,
    @SerialName("candidate_role") val candidateRole: Role,
    @SerialName("created_at") val createdAt: String,
)

/** `GET /me/suggestion`: cel mult o sugestie, doar pentru omul însuși (principiul 5). */
@Serializable
data class SuggestionResponse(val suggestion: SuggestionOut? = null)

@Serializable
data class SuggestionActionResponse(
    val state: SuggestionState,
    val decision: GateDecision? = null,
)
