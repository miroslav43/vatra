package ro.vatra.ui.helper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.Urgency
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.helpHeadline
import ro.vatra.ui.theme.incidentStateText
import ro.vatra.ui.theme.urgencyText

/** O cerere de ajutor: „Bunica Maria are nevoie de ajutor: posibilă fraudă bancară”, urgența, ora. */
@Composable
fun HelpRequestCard(item: InboxItem, onOpen: (String) -> Unit) {
    val background = when {
        item.state == IncidentState.CLOSED -> VatraColors.PaperMuted
        item.urgency == Urgency.HIGH -> VatraColors.DangerContainer
        else -> VatraColors.EmberContainer
    }
    Surface(color = background, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(helpHeadline(item.subjectName, item.kind, item.situation), style = MaterialTheme.typography.titleLarge)
            val details = listOfNotNull(
                urgencyText(item.urgency),
                formatLocalTime(item.createdAt),
                incidentStateText(item.state),
            )
            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            val incidentId = item.incidentId
            if (incidentId != null) {
                BigButton(text = "Deschide cererea", onClick = { onOpen(incidentId) })
            }
        }
    }
}

/** Starea scutului unui minor: „Scutul lui Andrei: activ” sau „oprit”. Nimic altceva. */
@Composable
fun ShieldStatusCard(item: InboxItem) {
    val status = when (item.active) {
        true -> "activ"
        false -> "oprit"
        null -> "necunoscut"
    }
    InfoCard {
        Text("Scutul ${RomanianNames.genitive(item.subjectName)}: $status", style = MaterialTheme.typography.titleMedium)
        Text(formatLocalTime(item.createdAt), style = MaterialTheme.typography.bodyMedium)
    }
}
