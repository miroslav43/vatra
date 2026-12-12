package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Planul comun și întrebarea „a ajutat?”: oglinda backend/app/contracts_plans.py (rutele `me/plans`).
 * Enumerările (PlanKind, PlanState, PlanAnswer) sunt în Contracts.kt.
 */

/** Câte planuri ACTIVE poate avea un om în același timp. */
const val MAX_ACTIVE_PLANS = 5

/** Cât timp se mai văd planurile încheiate în `GET /me/plans`. */
const val ENDED_PLANS_VISIBLE_DAYS = 30

/** `POST /me/plans`: propun un plan unui om din familia mea. */
@Serializable
data class PlanCreate(
    @SerialName("partner_id") val partnerId: String,
    val kind: PlanKind,
) {
    init {
        require(partnerId.length in 1..MEMBER_ID_MAX_LENGTH) { "partner_id: 1–$MEMBER_ID_MAX_LENGTH caractere" }
    }
}

/** `POST /me/plans/{id}/answer`: răspunsul meu la „A ajutat planul?”, o singură dată. */
@Serializable
data class PlanAnswerRequest(val answer: PlanAnswer)

/**
 * Un plan văzut de unul dintre cei doi participanți. [partner] este celălalt om; [questionDue] e doar
 * pentru mine. [myAnswer] și [partnerAnswer] sunt doar HELPED sau NOT_REALLY: SKIPPED nu se arată nimănui.
 */
@Serializable
data class PlanOut(
    val id: String,
    val kind: PlanKind,
    val state: PlanState,
    @SerialName("proposed_by_me") val proposedByMe: Boolean,
    val partner: PersonRef,
    @SerialName("created_at") val createdAt: String,
    @SerialName("accepted_at") val acceptedAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("ended_by_me") val endedByMe: Boolean? = null,
    @SerialName("question_due") val questionDue: Boolean = false,
    @SerialName("my_answer") val myAnswer: PlanAnswer? = null,
    @SerialName("partner_answer") val partnerAnswer: PlanAnswer? = null,
)
