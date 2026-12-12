package ro.vatra.ui.consents

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.SignalType
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.SwitchRow
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.signalTypeLabel

/** Un consimțământ: „Cerere de ajutor către Andrei”, comutatorul auto_send și „Oprește”. */
@Composable
fun ConsentCard(
    consent: ConsentOut,
    busy: Boolean,
    onAutoSendChange: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    val stopped = consent.revokedAt != null
    GroupedList {
        ListRow(
            title = signalTypeLabel(consent.signalType),
            detail = listOfNotNull(
                "Către ${consent.recipientName}",
                consent.expiresAt?.takeIf { !stopped }?.let { "Valabil până: ${formatLocalTime(it)}" },
            ).joinToString("\n"),
            leading = { Avatar(consent.recipientName, consent.recipientId) },
            trailing = {
                if (stopped) {
                    StatusPill("Oprit", MaterialTheme.colorScheme.onSurfaceVariant, VatraColors.Canvas)
                } else {
                    StatusPill("Pornit", VatraColors.Safe, VatraColors.SafeContainer)
                }
            },
        )
        if (stopped) {
            CardNote("Nu mai pleacă nimic spre ${consent.recipientName}.")
            return@GroupedList
        }
        when (consent.signalType) {
            SignalType.HELP_REQUEST -> {
                RowDivider(inset = false)
                SwitchRow(
                    title = "Trimite automat la risc mare",
                    detail = if (consent.autoSend) {
                        "Dacă Vatra vede un pericol mare, îi cere singură ajutorul ${RomanianNames.genitive(consent.recipientName)}."
                    } else {
                        "Vatra te întreabă întâi, apoi trimite cererea doar dacă vrei tu."
                    },
                    checked = consent.autoSend,
                    enabled = !busy,
                    onChange = onAutoSendChange,
                )
            }
            SignalType.ALL_GOOD -> CardNote(
                "O dată pe săptămână pleacă singur un rezumat cu numere: câte mesaje ai verificat, câte avertizări ai " +
                    "primit și câte cereri de ajutor ai trimis. Fără mesaje, nume sau ore.",
            )
            else -> Unit
        }
        RowDivider(inset = false)
        ListRow(title = "Oprește", titleColor = MaterialTheme.colorScheme.error, enabled = !busy, onClick = onStop, trailing = {})
    }
}

@Composable
private fun CardNote(text: String) {
    SecondaryText(text, modifier = Modifier.padding(horizontal = VatraDimens.Gap).padding(bottom = VatraDimens.Gap))
}
