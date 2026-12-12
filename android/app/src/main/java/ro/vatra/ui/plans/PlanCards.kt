package ro.vatra.ui.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/*
 * Cardurile din „Planurile noastre”. Fiecare card arată numele planului și fraza lui, la persoana
 * întâi, cu numele celuilalt. Butoanele sunt dezactivate cât o acțiune e în curs ([busy]).
 */

/** „A ajutat planul «…»?”, cu „Da, a ajutat”, „Nu prea” și „Sar peste”; se pune o singură dată. */
@Composable
fun QuestionCard(plan: PlanOut, busy: Boolean, onAnswer: (PlanAnswer) -> Unit) {
    val partner = plan.partner.displayName
    ColoredCard(VatraColors.CalmContainer) {
        Text(PlanTexts.question(plan.kind), style = MaterialTheme.typography.titleLarge)
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        Text(PlanTexts.answerVisibility(partner), style = MaterialTheme.typography.bodyMedium)
        BigButton(text = "Da, a ajutat", color = VatraColors.Safe, enabled = !busy, onClick = { onAnswer(PlanAnswer.HELPED) })
        SecondaryButton(text = "Nu prea", enabled = !busy, onClick = { onAnswer(PlanAnswer.NOT_REALLY) })
        QuietButton(text = "Sar peste", enabled = !busy, onClick = { onAnswer(PlanAnswer.SKIPPED) })
    }
}

/** O propunere primită: „Accept” și „Nu acum” (care doar șterge propunerea). */
@Composable
fun IncomingCard(plan: PlanOut, busy: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    val partner = plan.partner.displayName
    ColoredCard(VatraColors.EmberContainer) {
        Text(PlanTexts.incomingHeader(partner), style = MaterialTheme.typography.titleMedium)
        Text(PlanTexts.title(plan.kind), style = MaterialTheme.typography.titleLarge)
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        BigButton(text = "Accept", color = VatraColors.Calm, enabled = !busy, onClick = onAccept)
        SecondaryButton(text = "Nu acum", enabled = !busy, onClick = onDecline)
        Text("„Nu acum” doar șterge propunerea. Nu pleacă niciun mesaj.", style = MaterialTheme.typography.bodyMedium)
    }
}

/** Un plan pornit: cu cine, de când, răspunsurile vizibile și „Încheie planul”. */
@Composable
fun ActiveCard(plan: PlanOut, busy: Boolean, onEnd: () -> Unit) {
    InfoCard {
        Text(PlanTexts.title(plan.kind), style = MaterialTheme.typography.titleLarge)
        Text(PlanTexts.sentence(plan.kind, plan.partner.displayName), style = MaterialTheme.typography.bodyLarge)
        Text(PlanTexts.activeSince(plan), style = MaterialTheme.typography.bodyMedium)
        PlanTexts.answersLine(plan)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        SecondaryButton(text = "Încheie planul", enabled = !busy, onClick = onEnd)
    }
}

/** O propunere a mea, încă neacceptată; o pot retrage (se șterge, fără urmă). */
@Composable
fun OutgoingCard(plan: PlanOut, busy: Boolean, onWithdraw: () -> Unit) {
    val partner = plan.partner.displayName
    InfoCard {
        Text(PlanTexts.outgoingHeader(partner), style = MaterialTheme.typography.titleMedium)
        Text(PlanTexts.title(plan.kind), style = MaterialTheme.typography.titleLarge)
        Text(PlanTexts.sentence(plan.kind, partner), style = MaterialTheme.typography.bodyLarge)
        Text("Planul pornește când $partner îl acceptă.", style = MaterialTheme.typography.bodyMedium)
        QuietButton(text = "Retrage propunerea", enabled = !busy, onClick = onWithdraw)
    }
}

/** Un plan încheiat în ultimele 30 de zile: cine l-a încheiat și ce s-a răspuns. */
@Composable
fun EndedCard(plan: PlanOut) {
    InfoCard {
        Text(PlanTexts.title(plan.kind), style = MaterialTheme.typography.titleMedium)
        Text(PlanTexts.sentence(plan.kind, plan.partner.displayName), style = MaterialTheme.typography.bodyMedium)
        Text(PlanTexts.endedLine(plan), style = MaterialTheme.typography.bodyMedium)
        PlanTexts.answersLine(plan)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Confirmarea pentru „Încheie planul”. */
@Composable
fun EndPlanDialog(plan: PlanOut, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Închei planul?") },
        text = {
            Text(
                "Planul «${PlanTexts.title(plan.kind)}» se încheie pentru amândoi. " +
                    "${plan.partner.displayName} vede că l-ai încheiat.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Da, încheie") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț") } },
    )
}

@Composable
private fun ColoredCard(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = color, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** Acțiune discretă, cu text („Sar peste”, „Retrage propunerea”); se poate dezactiva. */
@Composable
private fun QuietButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}
