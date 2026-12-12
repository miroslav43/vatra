package ro.vatra.ui.consents

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.SignalType
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.signalTypeLabel

/** Un consimțământ: „Cerere de ajutor → Andrei”, comutatorul auto_send și „Oprește”. */
@Composable
fun ConsentCard(
    consent: ConsentOut,
    busy: Boolean,
    onAutoSendChange: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    InfoCard {
        Text(
            "${signalTypeLabel(consent.signalType)} → ${consent.recipientName}",
            style = MaterialTheme.typography.titleLarge,
        )
        if (consent.revokedAt != null) {
            Text("Oprit. Nu mai pleacă nimic spre ${consent.recipientName}.", style = MaterialTheme.typography.bodyLarge)
            return@InfoCard
        }
        if (consent.signalType == SignalType.HELP_REQUEST) {
            AutoSendRow(checked = consent.autoSend, enabled = !busy, onChange = onAutoSendChange)
            Text(
                if (consent.autoSend) {
                    "Dacă Vatra vede un pericol mare, îi cere singură ajutorul ${RomanianNames.genitive(consent.recipientName)}."
                } else {
                    "Vatra te întreabă întâi, apoi trimite cererea doar dacă vrei tu."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (consent.signalType == SignalType.ALL_GOOD) {
            Text(
                "O dată pe săptămână pleacă singur un rezumat cu numere: câte mesaje ai verificat, " +
                    "câte avertizări ai primit și câte cereri de ajutor ai trimis. Fără mesaje, nume sau ore.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        consent.expiresAt?.let { Text("Valabil până: ${formatLocalTime(it)}", style = MaterialTheme.typography.bodySmall) }
        SecondaryButton(text = "Oprește", onClick = onStop, enabled = !busy)
    }
}

@Composable
private fun AutoSendRow(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VatraDimens.ButtonHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(
            "Trimite automat la risc mare",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
