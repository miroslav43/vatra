package ro.vatra.ui.elder

import ro.vatra.ui.theme.VatraColors
import ro.vatra.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import ro.vatra.core.db.OutboxItem
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.IncidentState
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind

/**
 * Etapele cererii „Ajutor acum”, afișate separat (F4): în așteptare (doar pe telefon), trimisă (a
 * ajuns la server), primită (omul de sprijin a deschis-o), preluată, închisă. FAILED e separat.
 */
enum class HelpStage(val label: String) {
    PENDING("În așteptare"),
    SENT("Trimisă"),
    RECEIVED("Primită"),
    ACCEPTED("Preluată"),
    CLOSED("Închisă"),
    FAILED("Netrimisă"),
}

private val PROGRESS = listOf(HelpStage.PENDING, HelpStage.SENT, HelpStage.RECEIVED, HelpStage.ACCEPTED, HelpStage.CLOSED)
private val RECEIVED_STATUSES = setOf(DeliveryStatus.DELIVERED, DeliveryStatus.ACKNOWLEDGED)

/** Etapa curentă, din coada locală (Room) și din `GET /incidents/{id}`. */
fun helpStage(outbox: OutboxItem?, incident: IncidentOut?): HelpStage = when {
    outbox?.status == DeliveryStatus.FAILED -> HelpStage.FAILED
    outbox == null || outbox.status == DeliveryStatus.PENDING -> HelpStage.PENDING
    incident?.state == IncidentState.CLOSED -> HelpStage.CLOSED
    incident?.state == IncidentState.ACCEPTED -> HelpStage.ACCEPTED
    incident?.deliveryStatus in RECEIVED_STATUSES -> HelpStage.RECEIVED
    incident?.deliveryStatus == DeliveryStatus.FAILED -> HelpStage.FAILED
    else -> HelpStage.SENT
}

private fun stageExplanation(stage: HelpStage, helperName: String?): String {
    val helper = helperName ?: "Omul tău de sprijin"
    return when (stage) {
        HelpStage.PENDING -> "Cererea e pe telefon. Pleacă singură imediat ce ai internet."
        HelpStage.SENT -> "Cererea a plecat. Așteptăm să o vadă cineva."
        HelpStage.RECEIVED -> "$helper a primit cererea."
        HelpStage.ACCEPTED -> "$helper a preluat cererea și te sună."
        HelpStage.CLOSED -> "Cererea s-a încheiat."
        HelpStage.FAILED -> "Nu am putut trimite cererea. Sună direct pe cineva de mai sus."
    }
}

/** Starea cererii: mesajul mare al etapei curente și lista etapelor, bifate pe rând. */
@Composable
fun HelpStatusPanel(stage: HelpStage, helperName: String?, connectionProblem: Boolean) {
    if (stage == HelpStage.FAILED) {
        MessageBox(stageExplanation(stage, helperName), MessageKind.ERROR)
        return
    }
    InfoCard {
        Text("Cererea ta: ${stage.label}", style = MaterialTheme.typography.titleLarge)
        Text(stageExplanation(stage, helperName), style = MaterialTheme.typography.bodyLarge)
        val reached = PROGRESS.indexOf(stage)
        PROGRESS.forEachIndexed { index, step ->
            val done = index <= reached
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(if (done) R.drawable.ic_check_circle_fill else R.drawable.ic_circle),
                    contentDescription = if (done) "Făcut" else "Urmează",
                    tint = if (done) VatraColors.Safe else VatraColors.Outline,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = step.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (index == reached) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        if (connectionProblem && stage != HelpStage.PENDING) {
            Text("Nu am legătură cu serverul acum. Încerc din nou.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
