package ro.vatra.ui.plans

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

/**
 * „Planurile noastre” (`GET /me/plans`): întrebările „A ajutat?”, propunerile primite, planurile pornite,
 * propunerile mele și cele încheiate în ultimele 30 de zile. Lista se citește când ecranul apare și după
 * fiecare acțiune; fără polling și fără notificări (principiul 9).
 */
@Composable
fun PlansScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    var plans by remember { mutableStateOf<List<PlanOut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var proposing by rememberSaveable { mutableStateOf(false) }
    var toEnd by remember { mutableStateOf<PlanOut?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = loadPlans()) {
            is UiResult.Ok -> {
                plans = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { reload() } }

    /** O acțiune pe un plan: blochează butoanele, arată confirmarea sau eroarea, apoi recitește lista. */
    fun act(success: String, action: suspend () -> UiResult<*>) {
        if (busy) return
        busy = true
        notice = null
        error = null
        scope.launch {
            when (val result = action()) {
                is UiResult.Ok -> notice = success
                is UiResult.Error -> error = result.message
            }
            reload()
            busy = false
        }
    }

    if (proposing) {
        BackHandler { proposing = false }
        ProposePlanView(
            onSent = { message ->
                proposing = false
                notice = message
                scope.launch { reload() }
            },
            onCancel = { proposing = false },
        )
        return
    }

    toEnd?.let { plan ->
        EndPlanDialog(
            plan = plan,
            onConfirm = {
                toEnd = null
                act("Planul s-a încheiat pentru amândoi.") { endPlan(plan.id) }
            },
            onDismiss = { toEnd = null },
        )
    }

    PlansContent(
        plans = plans,
        notice = notice,
        error = error,
        busy = busy,
        onBack = tabBack(nav, Routes.plans),
        onPropose = {
            notice = null
            proposing = true
        },
        actions = PlanActions(
            onAnswer = { plan, answer -> act(answerNotice(plan, answer)) { answerPlan(plan.id, answer) } },
            onAccept = { plan -> act("Planul a pornit pentru amândoi.") { acceptPlan(plan.id) } },
            onDecline = { plan -> act("Am șters propunerea.") { declinePlan(plan.id) } },
            onEnd = { plan -> toEnd = plan },
            onWithdraw = { plan -> act("Ai retras propunerea.") { endPlan(plan.id) } },
        ),
    )
}

class PlanActions(
    val onAnswer: (PlanOut, PlanAnswer) -> Unit,
    val onAccept: (PlanOut) -> Unit,
    val onDecline: (PlanOut) -> Unit,
    val onEnd: (PlanOut) -> Unit,
    val onWithdraw: (PlanOut) -> Unit,
)

@Composable
fun PlansContent(
    plans: List<PlanOut>?,
    notice: String?,
    error: String?,
    busy: Boolean,
    onBack: (() -> Unit)?,
    onPropose: () -> Unit,
    actions: PlanActions,
) {
    VatraScreen(title = "Planurile noastre", onBack = onBack) {
        SecondaryText("O înțelegere mică între doi oameni. O vedeți doar voi doi.")
        notice?.let { MessageBox(it, MessageKind.SUCCESS) }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        when {
            plans != null -> PlanSections(plans, busy, actions)
            error == null -> LoadingBlock()
        }
        // Plin doar când e singura acțiune; altfel, butonul plin e al planului care cere un răspuns.
        val waiting = plans.orEmpty().let { questionsDue(it).isNotEmpty() || incoming(it).isNotEmpty() }
        if (waiting) {
            SecondaryButton(text = "Propune un plan", enabled = !busy, onClick = onPropose)
        } else {
            BigButton(text = "Propune un plan", enabled = !busy, onClick = onPropose)
        }
    }
}

@Composable
private fun PlanSections(plans: List<PlanOut>, busy: Boolean, actions: PlanActions) {
    if (plans.isEmpty()) {
        EmptyState(
            R.drawable.ic_event,
            "Niciun plan încă",
            "De exemplu: înainte să trimiți bani, suni pe cineva drag.",
        )
        return
    }
    questionsDue(plans).forEach { plan -> QuestionCard(plan, busy) { answer -> actions.onAnswer(plan, answer) } }
    PlanSection("Propuneri primite", incoming(plans)) { plan ->
        IncomingCard(plan, busy, onAccept = { actions.onAccept(plan) }, onDecline = { actions.onDecline(plan) })
    }
    PlanSection("Planuri pornite", activePlans(plans)) { plan -> ActiveCard(plan, busy, onEnd = { actions.onEnd(plan) }) }
    PlanSection("Propuse de mine", outgoing(plans)) { plan ->
        OutgoingCard(plan, busy, onWithdraw = { actions.onWithdraw(plan) })
    }
    val ended = endedPlans(plans)
    if (ended.isNotEmpty()) {
        SectionTitle("Încheiate în ultima lună")
        EndedPlans(ended)
    }
}

@Composable
private fun PlanSection(title: String, plans: List<PlanOut>, card: @Composable (PlanOut) -> Unit) {
    if (plans.isEmpty()) return
    SectionTitle(title)
    plans.forEach { plan -> card(plan) }
}

private fun answerNotice(plan: PlanOut, answer: PlanAnswer): String = when (answer) {
    PlanAnswer.SKIPPED -> "Bine. Nu te mai întreb."
    else -> "Mulțumesc. Răspunsul tău îl vede și ${plan.partner.displayName}."
}
