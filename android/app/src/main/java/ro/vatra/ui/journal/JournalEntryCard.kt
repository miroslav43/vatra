package ro.vatra.ui.journal

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import ro.vatra.core.db.JournalEntryEntity
import ro.vatra.core.model.GateDecision
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.signalTypeLabel

/**
 * O intrare din jurnal: „Cerere de ajutor → Andrei”, ora locală, câmpurile trimise (doar numele lor,
 * cu etichete românești) și decizia porții: „Trimis” sau „Respins: <motiv>”.
 */
@Composable
fun JournalEntryCard(entry: JournalEntryEntity) {
    InfoCard {
        val recipient = entry.recipientName ?: "nimeni"
        Text("${signalTypeLabel(entry.signalType)} → $recipient", style = MaterialTheme.typography.titleLarge)
        Text(formatLocalTime(entry.createdAt), style = MaterialTheme.typography.bodyMedium)
        Text(
            decisionText(entry.decision, entry.reason),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = if (entry.decision == GateDecision.ALLOW) VatraColors.Safe else VatraColors.Danger,
        )
        val main = mainFieldLabels(entry.fields)
        if (main.isNotEmpty()) {
            val verb = if (entry.decision == GateDecision.ALLOW) "Ce a aflat" else "Ce ar fi aflat"
            Text("$verb: ${main.joinToString(", ")}", style = MaterialTheme.typography.bodyLarge)
        }
        val technical = technicalFieldLabels(entry.fields)
        if (technical.isNotEmpty()) {
            Text("Date tehnice: ${technical.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
        }
        entry.grantVersion?.let {
            Text("După acordul tău, versiunea $it", style = MaterialTheme.typography.bodySmall)
        }
    }
}
