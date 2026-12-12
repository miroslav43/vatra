package ro.vatra.ui.plans

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanOut
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.PersonHeader
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SmallLink

/*
 * Cardurile din „Planurile noastre”. Fiecare card arată numele planului și fraza lui, la persoana
 * întâi, cu numele celuilalt. Butoanele sunt dezactivate cât o acțiune e în curs ([busy]).
 */

/** Capul cardului: cu cine e planul, ce plan e și, pe scurt, în ce fază. */
@Composable
private fun PlanHeader(plan: PlanOut, title: String, detail: String) =
    PersonHeader(plan.partner.displayName, plan.partner.id, title, detail)

/** „A ajutat planul «…»?”, cu „Da, a ajutat”, „Nu prea” și „Sar peste”; se pune o singură dată. */
@Composable
fun QuestionCard(plan: PlanOut, busy: Boolean, onAnswer: (PlanAnswer) -> Unit) {
    val partner = plan.partner.displayName
    InfoCard {
        PlanHeader(plan, PlanTexts.question(plan.kind), "Cu $partner")
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        BigButton(text = "Da, a ajutat", enabled = !busy, onClick = { onAnswer(PlanAnswer.HELPED) })
        SecondaryButton(text = "Nu prea", enabled = !busy, onClick = { onAnswer(PlanAnswer.NOT_REALLY) })
        SmallLink("Sar peste", onClick = { if (!busy) onAnswer(PlanAnswer.SKIPPED) })
        SecondaryText(PlanTexts.answerVisibility(partner))
    }
}

/** O propunere primită: „Accept” și „Nu acum” (care doar șterge propunerea). */
@Composable
fun IncomingCard(plan: PlanOut, busy: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    val partner = plan.partner.displayName
    InfoCard {
        PlanHeader(plan, PlanTexts.title(plan.kind), PlanTexts.incomingHeader(partner))
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        BigButton(text = "Accept", enabled = !busy, onClick = onAccept)
        SecondaryButton(text = "Nu acum", enabled = !busy, onClick = onDecline)
        SecondaryText("„Nu acum” doar șterge propunerea. Nu pleacă niciun mesaj.")
    }
}

/** Un plan pornit: cu cine, de când, răspunsurile vizibile și „Încheie planul”. */
@Composable
fun ActiveCard(plan: PlanOut, busy: Boolean, onEnd: () -> Unit) {
    InfoCard {
        PlanHeader(plan, PlanTexts.title(plan.kind), PlanTexts.activeSince(plan))
        Text(PlanTexts.sentence(plan.kind, plan.partner.displayName), style = MaterialTheme.typography.bodyLarge)
        PlanTexts.answersLine(plan)?.let { SecondaryText(it) }
        SmallLink("Încheie planul", onClick = { if (!busy) onEnd() })
    }
}

/** O propunere a mea, încă neacceptată; o pot retrage (se șterge, fără urmă). */
@Composable
fun OutgoingCard(plan: PlanOut, busy: Boolean, onWithdraw: () -> Unit) {
    val partner = plan.partner.displayName
    InfoCard {
        PlanHeader(plan, PlanTexts.title(plan.kind), PlanTexts.outgoingHeader(partner))
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        SecondaryText("Planul pornește când $partner îl acceptă.")
        SmallLink("Retrage propunerea", onClick = { if (!busy) onWithdraw() })
    }
}

/** Planurile încheiate în ultimele 30 de zile: cine le-a încheiat și ce s-a răspuns. */
@Composable
fun EndedPlans(plans: List<PlanOut>) {
    GroupedList {
        plans.forEachIndexed { index, plan ->
            if (index > 0) RowDivider()
            ListRow(
                title = PlanTexts.title(plan.kind),
                detail = listOfNotNull(PlanTexts.endedLine(plan), PlanTexts.answersLine(plan)).joinToString("\n"),
                leading = { Avatar(plan.partner.displayName, plan.partner.id) },
            )
        }
    }
}

/** Confirmarea pentru „Încheie planul”. */
@Composable
fun EndPlanDialog(plan: PlanOut, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "Închei planul?",
        text = "Planul „${PlanTexts.title(plan.kind)}” se încheie pentru amândoi. " +
            "${plan.partner.displayName} vede că l-ai încheiat.",
        confirm = "Da, încheie",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
    )
}
