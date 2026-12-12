package ro.vatra.ui.plans

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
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

    VatraScreen(title = "Planurile noastre", onBack = { nav.popBackStack() }) {
        Text(
            "Un plan e o înțelegere mică între doi oameni din familie. Îl vedeți doar voi doi. " +
                "Nu vin notificări: propunerile apar aici când deschizi aplicația.",
            style = MaterialTheme.typography.bodyLarge,
        )
        notice?.let { MessageBox(it, MessageKind.SUCCESS) }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        val current = plans
        if (current == null) {
            if (error == null) LoadingBlock()
        } else {
            PlanSections(
                plans = current,
                busy = busy,
                onAnswer = { plan, answer -> act(answerNotice(plan, answer)) { answerPlan(plan.id, answer) } },
                onAccept = { plan -> act("Planul a pornit pentru amândoi.") { acceptPlan(plan.id) } },
                onDecline = { plan -> act("Am șters propunerea.") { declinePlan(plan.id) } },
                onEnd = { plan -> toEnd = plan },
                onWithdraw = { plan -> act("Ai retras propunerea.") { endPlan(plan.id) } },
            )
        }
        BigButton(text = "Propune un plan", color = VatraColors.Calm, enabled = !busy, onClick = {
            notice = null
            proposing = true
        })
    }
}

@Composable
private fun PlanSections(
    plans: List<PlanOut>,
    busy: Boolean,
    onAnswer: (PlanOut, PlanAnswer) -> Unit,
    onAccept: (PlanOut) -> Unit,
    onDecline: (PlanOut) -> Unit,
    onEnd: (PlanOut) -> Unit,
    onWithdraw: (PlanOut) -> Unit,
) {
    if (plans.isEmpty()) {
        Text(
            "Nu aveți încă niciun plan. De exemplu: înainte să trimiți bani, îl suni pe cineva drag.",
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    questionsDue(plans).forEach { plan -> QuestionCard(plan, busy) { answer -> onAnswer(plan, answer) } }
    Section("Propuneri primite", incoming(plans)) { plan ->
        IncomingCard(plan, busy, onAccept = { onAccept(plan) }, onDecline = { onDecline(plan) })
    }
    Section("Planuri pornite", activePlans(plans)) { plan -> ActiveCard(plan, busy, onEnd = { onEnd(plan) }) }
    Section("Propuse de mine", outgoing(plans)) { plan -> OutgoingCard(plan, busy, onWithdraw = { onWithdraw(plan) }) }
    Section("Încheiate în ultima lună", endedPlans(plans)) { plan -> EndedCard(plan) }
}

@Composable
private fun Section(title: String, plans: List<PlanOut>, card: @Composable (PlanOut) -> Unit) {
    if (plans.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleLarge)
    plans.forEach { plan -> card(plan) }
}

private fun answerNotice(plan: PlanOut, answer: PlanAnswer): String = when (answer) {
    PlanAnswer.SKIPPED -> "Bine. Nu te mai întreb."
    else -> "Mulțumesc. Răspunsul tău îl vede și ${plan.partner.displayName}."
}
