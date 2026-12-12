package ro.vatra.ui.availability

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.R
import ro.vatra.ui.theme.Choice
import ro.vatra.ui.theme.ChoiceGroup
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SwitchRow
import java.time.LocalTime

/** Fusul orar: un rând cu alegerea de acum; lista se deschide doar la atingere. */
@Composable
fun ZonePicker(options: List<ZoneOption>, selected: String, enabled: Boolean, onSelect: (String) -> Unit, startOpen: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(startOpen) }
    GroupedList {
        ListRow(
            title = "Fusul orar",
            detail = options.firstOrNull { it.id == selected }?.label ?: selected,
            enabled = enabled,
            onClick = { open = !open },
            leading = { IconTile(R.drawable.ic_globe) },
            trailing = { SecondaryText(if (open) "Închide" else "Schimbă") },
        )
    }
    if (open) {
        ChoiceGroup(
            choices = options.map { Choice(it.id, it.label) },
            selected = selected,
            enabled = enabled,
            onSelect = { id ->
                onSelect(id)
                open = false
            },
        )
    }
}

/** Comutatorul „Ore de liniște” și, când e pornit, cele două ore. */
@Composable
fun QuietHours(
    quiet: Boolean,
    from: LocalTime,
    to: LocalTime,
    enabled: Boolean,
    onQuiet: (Boolean) -> Unit,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
) {
    GroupedList {
        SwitchRow(
            title = "Ore de liniște",
            detail = "Cererile ajung întâi la ceilalți",
            checked = quiet,
            enabled = enabled,
            onChange = onQuiet,
        )
        if (quiet) {
            RowDivider(inset = false)
            TimeRow("De la", from, enabled, onPickFrom)
            RowDivider(inset = false)
            TimeRow("Până la", to, enabled, onPickTo)
        }
    }
}

@Composable
private fun TimeRow(title: String, time: LocalTime, enabled: Boolean, onClick: () -> Unit) {
    ListRow(
        title = title,
        enabled = enabled,
        onClick = onClick,
        trailing = {
            Text(clockText(time), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        },
    )
}

/** Alegerea unei ore (24 h), într-un dialog; „Gata” o păstrează, „Renunț” nu schimbă nimic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuietTimeDialog(title: String, initial: LocalTime, onConfirm: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) {
                Text("Gata", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț", style = MaterialTheme.typography.labelLarge) } },
    )
}
