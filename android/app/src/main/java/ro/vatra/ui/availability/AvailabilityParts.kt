package ro.vatra.ui.availability

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.VatraDimens
import java.time.LocalTime

/** Lista fusurilor, câte un rând cu buton radio (toată linia se poate apăsa). */
@Composable
fun ZonePicker(options: List<ZoneOption>, selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = VatraDimens.ButtonHeight)
                    .selectable(
                        selected = option.id == selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(option.id) },
                    ),
            ) {
                RadioButton(selected = option.id == selected, onClick = null, enabled = enabled)
                Text(option.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Comutatorul „Ore de liniște”, pe toată lățimea. */
@Composable
fun QuietSwitch(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VatraDimens.ButtonHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Text("Ore de liniște", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Alegerea unei ore (24 h), într-un dialog; „Gata” o păstrează, „Renunț” nu schimbă nimic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuietTimeDialog(title: String, initial: LocalTime, onConfirm: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text("Gata") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț") } },
    )
}
