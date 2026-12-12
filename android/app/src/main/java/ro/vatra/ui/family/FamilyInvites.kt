package ro.vatra.ui.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.InviteItem
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.formatLocalTime

/**
 * „Invitații trimise”: codurile încă bune, pentru un om nou. Fiecare se poate trimite din nou sau anula. Doar
 * adulții le văd. Nu se arată nimic dacă nu e nicio invitație.
 */
@Composable
fun InvitesList(invites: List<InviteItem>, onResend: (InviteItem) -> Unit, onCancel: (InviteItem) -> Unit) {
    var askCancel by remember { mutableStateOf<InviteItem?>(null) }
    if (invites.isEmpty()) return
    SectionTitle("Invitații trimise")
    GroupedList {
        invites.forEachIndexed { index, invite ->
            if (index > 0) RowDivider(inset = false)
            Column {
                ListRow(title = invite.displayName, detail = inviteDetail(invite))
                Row(
                    modifier = Modifier.padding(horizontal = VatraDimens.Gap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val style = MaterialTheme.typography.labelMedium
                    TextButton(onClick = { onResend(invite) }) { Text("Trimite din nou", style = style) }
                    TextButton(onClick = { askCancel = invite }) {
                        Text("Anulează", style = style, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    askCancel?.let { invite ->
        ConfirmDialog(
            title = "Anulezi invitația?",
            text = "Codul pentru ${invite.displayName} nu va mai merge.",
            confirm = "Anulează invitația",
            destructive = true,
            onDismiss = { askCancel = null },
            onConfirm = { onCancel(invite) },
        )
    }
}

private fun inviteDetail(invite: InviteItem): String {
    val until = invite.expiresAt?.let { " · până ${formatLocalTime(it)}" }.orEmpty()
    return "${roleLabel(invite.role)} · ${spacedCode(invite.code)}$until"
}
