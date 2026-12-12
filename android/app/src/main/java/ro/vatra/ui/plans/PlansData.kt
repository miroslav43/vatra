package ro.vatra.ui.plans

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.OkResponse
import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanAnswerRequest
import ro.vatra.core.model.PlanCreate
import ro.vatra.core.model.PlanKind
import ro.vatra.core.model.PlanOut
import ro.vatra.core.model.PlanState
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/*
 * Planul comun: apelurile la server și regulile mici folosite de ecrane. Fără notificări și fără
 * polling în fundal (principiul 9): lista se citește doar când omul deschide ecranul.
 */

private const val TAG = "VatraPlans"
private const val MAX_DETAIL_LENGTH = 300

/** Codurile la care serverul nostru scrie un mesaj pentru om (dublură, limită, altă familie). */
private val READABLE_CODES = setOf(403, 404, 409, 422)

suspend fun loadPlans(): UiResult<List<PlanOut>> = planCall("planurile") { Net.api().plans() }

suspend fun proposePlan(partnerId: String, kind: PlanKind): UiResult<PlanOut> =
    planCall("propunerea") { Net.api().proposePlan(PlanCreate(partnerId = partnerId, kind = kind)) }

suspend fun acceptPlan(planId: String): UiResult<PlanOut> = planCall("acceptarea") { Net.api().acceptPlan(planId) }

suspend fun declinePlan(planId: String): UiResult<OkResponse> = planCall("nu acum") { Net.api().declinePlan(planId) }

/** Încheie un plan pornit sau retrage propunerea mea (care se șterge, fără urmă). */
suspend fun endPlan(planId: String): UiResult<OkResponse> = planCall("încheierea") { Net.api().endPlan(planId) }

suspend fun answerPlan(planId: String, answer: PlanAnswer): UiResult<PlanOut> =
    planCall("răspunsul") { Net.api().answerPlan(planId, PlanAnswerRequest(answer)) }

/** Planul despre scut are sens doar cu un copil care are scutul; restul se pot face între oricare doi. */
fun allowedKinds(me: MemberOut?, partner: MemberOut): List<PlanKind> =
    PlanKind.entries.filter { kind -> kind != PlanKind.SHIELD_TALK || me?.isMinor == true || partner.isMinor }

/** Propunerile primite: le văd doar eu, ca partener. */
fun incoming(plans: List<PlanOut>): List<PlanOut> =
    plans.filter { it.state == PlanState.PROPOSED && !it.proposedByMe }

fun outgoing(plans: List<PlanOut>): List<PlanOut> =
    plans.filter { it.state == PlanState.PROPOSED && it.proposedByMe }

fun questionsDue(plans: List<PlanOut>): List<PlanOut> =
    plans.filter { it.state == PlanState.ACTIVE && it.questionDue }

fun activePlans(plans: List<PlanOut>): List<PlanOut> =
    plans.filter { it.state == PlanState.ACTIVE && !it.questionDue }

fun endedPlans(plans: List<PlanOut>): List<PlanOut> = plans.filter { it.state == PlanState.ENDED }

/**
 * Textul cardului discret de pe ecranul principal, sau null dacă nu e nimic de făcut. Fără contoare:
 * vorbește doar despre primul lucru (întâi o întrebare, apoi o propunere).
 */
fun homeNudge(plans: List<PlanOut>): String? {
    questionsDue(plans).firstOrNull()?.let { return "O întrebare scurtă despre planul cu ${it.partner.displayName}." }
    incoming(plans).firstOrNull()?.let { return "${it.partner.displayName} îți propune un plan." }
    return null
}

/**
 * Ca [uiCall], dar la 403/404/409/422 arată mesajul în română scris de serverul Vatra (`detail`),
 * de exemplu „Aveți deja acest plan, propus sau pornit.” În log ajung doar ce s-a cerut și codul.
 */
private suspend fun <T> planCall(what: String, block: suspend () -> T): UiResult<T> {
    var detail: String? = null
    val result = uiCall(TAG, what) {
        try {
            block()
        } catch (e: HttpException) {
            detail = serverDetail(e)
            throw e
        }
    }
    val message = detail
    return if (result is UiResult.Error && message != null) result.copy(message = message) else result
}

/** Retrofit păstrează deja corpul erorii în memorie, deci citirea nu mai merge în rețea. */
internal fun serverDetail(error: HttpException, codes: Set<Int> = READABLE_CODES): String? {
    if (error.code() !in codes) return null
    val body = try {
        error.response()?.errorBody()?.string()
    } catch (e: java.io.IOException) {
        null
    } ?: return null
    return try {
        val detail = Net.json.parseToJsonElement(body).jsonObject["detail"] as? JsonPrimitive
        detail?.takeIf { it.isString }?.content?.take(MAX_DETAIL_LENGTH)?.ifBlank { null }
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
