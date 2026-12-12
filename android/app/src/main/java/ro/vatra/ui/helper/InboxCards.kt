package ro.vatra.ui.helper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Urgency
import ro.vatra.ui.connection.FAMILY_SIGNAL_KINDS
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.helpHeadline
import ro.vatra.ui.theme.incidentStateText
import ro.vatra.ui.theme.urgencyText

/** O cerere de ajutor (nu starea scutului și nu o propunere sau un rezumat). */
internal val InboxItem.isRequest: Boolean
    get() = kind != SignalType.SHIELD_STATUS && kind !in FAMILY_SIGNAL_KINDS

internal val InboxItem.isOpenRequest: Boolean get() = isRequest && state != IncidentState.CLOSED

/** Ultima stare a scutului unui minor; null dacă nu a venit niciuna. */
internal fun shieldActive(memberId: String, inbox: List<InboxItem>): Boolean? =
    inbox.filter { it.kind == SignalType.SHIELD_STATUS && it.subjectId == memberId }
        .maxByOrNull { it.createdAt }
        ?.active

/** O cerere deschisă: „Bunica Maria are nevoie de ajutor: posibilă fraudă bancară”, urgența, ora. */
@Composable
fun HelpRequestCard(item: InboxItem, onOpen: (String) -> Unit) {
    val high = item.urgency == Urgency.HIGH
    InfoCard(color = if (high) VatraColors.DangerContainer else VatraColors.EmberContainer) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(item.subjectName, item.subjectId, size = 48.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(helpHeadline(item.subjectName, item.kind, item.situation), style = MaterialTheme.typography.titleLarge)
                Text(requestDetails(item), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item.incidentId?.let { id ->
            BigButton(
                text = "Vezi cererea",
                color = if (high) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                onClick = { onOpen(id) },
            )
        }
    }
}

/** O cerere încheiată, ca rând de listă. */
@Composable
fun ClosedRequestRow(item: InboxItem, onOpen: (String) -> Unit) {
    val incidentId = item.incidentId
    ListRow(
        title = helpHeadline(item.subjectName, item.kind, item.situation),
        detail = formatLocalTime(item.createdAt),
        onClick = if (incidentId != null) ({ onOpen(incidentId) }) else null,
        leading = { Avatar(item.subjectName, item.subjectId) },
    )
}

/** Două rânduri: cât de urgent și de când, apoi cine se ocupă. */
private fun requestDetails(item: InboxItem): String = listOfNotNull(
    listOfNotNull(urgencyText(item.urgency), formatLocalTime(item.createdAt)).joinToString(" · "),
    incidentStateText(item.state),
).joinToString("\n")
