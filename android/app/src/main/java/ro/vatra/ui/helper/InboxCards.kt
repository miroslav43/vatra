package ro.vatra.ui.helper

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/**
 * O cerere deschisă, ca un card de rezumat din Sănătate: rândul colorat „Cerere de ajutor · ora”, cine și ce,
 * cine se ocupă, apoi butonul. Roșu doar la urgență mare.
 */
@Composable
fun HelpRequestCard(item: InboxItem, onOpen: (String) -> Unit) {
    val high = item.urgency == Urgency.HIGH
    val tint = if (high) MaterialTheme.colorScheme.error else VatraColors.Attention
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(tint))
            Text(
                "Cerere de ajutor",
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                modifier = Modifier.weight(1f),
            )
            Text(formatLocalTime(item.createdAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(item.subjectName, item.subjectId, size = 44.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(helpHeadline(item.subjectName, item.kind, item.situation), style = MaterialTheme.typography.titleMedium)
                Text(
                    requestDetails(item),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

/** Cât de urgent și cine se ocupă (ora e în rândul de sus). */
private fun requestDetails(item: InboxItem): String =
    listOfNotNull(urgencyText(item.urgency), incidentStateText(item.state)).joinToString(" · ")
