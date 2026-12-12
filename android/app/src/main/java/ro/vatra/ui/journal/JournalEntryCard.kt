package ro.vatra.ui.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.core.db.JournalEntryEntity
import ro.vatra.core.model.GateDecision
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.signalTypeLabel

/**
 * O intrare din jurnal: „Cerere de ajutor”, către cine, ora locală, câmpurile trimise (doar numele lor,
 * cu etichete românești) și decizia porții: „Trimis” sau „Respins”, cu motivul.
 */
@Composable
fun JournalEntryCard(entry: JournalEntryEntity) {
    val sent = entry.decision == GateDecision.ALLOW
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(signalTypeLabel(entry.signalType), style = MaterialTheme.typography.titleMedium)
                SecondaryText("Către ${entry.recipientName ?: "nimeni"} · ${formatLocalTime(entry.createdAt)}")
            }
            if (sent) {
                StatusPill("Trimis", VatraColors.Safe, VatraColors.SafeContainer)
            } else {
                StatusPill("Respins", MaterialTheme.colorScheme.error, VatraColors.DangerContainer)
            }
        }
        if (!sent) Text("Motivul: ${rejectionReasonText(entry.reason)}", style = MaterialTheme.typography.bodyMedium)
        val main = mainFieldLabels(entry.fields)
        if (main.isNotEmpty()) {
            Text("${if (sent) "A aflat" else "Ar fi aflat"}: ${main.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
        }
        val technical = listOfNotNull(
            technicalFieldLabels(entry.fields).takeIf { it.isNotEmpty() }?.let { "Date tehnice: ${it.joinToString(", ")}" },
            entry.grantVersion?.let { "După acordul tău, versiunea $it" },
        )
        if (technical.isNotEmpty()) {
            Text(
                technical.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
