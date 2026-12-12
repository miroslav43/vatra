package ro.vatra.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ro.vatra.R

/*
 * Formulare și alegeri, aceleași pe toate ecranele: câmpul de text, comutatorul, lista din care alegi unul,
 * pașii, explicația care se deschide și confirmarea.
 */

/** Câmpul de text al aplicației. [large] e pentru coduri scurte, de scris cu atenție. */
@Composable
fun VatraField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (minLines == 1) 1 else 10,
    large: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = VatraColors.Paper,
            unfocusedContainerColor = VatraColors.Paper,
            disabledContainerColor = VatraColors.Paper,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Un comutator cu explicație. Tot rândul se apasă și e un singur control pentru TalkBack. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    detail: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = SemanticsRole.Switch, onValueChange = onChange)
            .heightIn(min = LocalVatraStyle.current.rowHeight)
            .padding(horizontal = VatraDimens.Gap, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) SecondaryText(detail)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** O variantă dintr-o listă în care se alege una singură. */
data class Choice<T>(val value: T, val title: String, val detail: String? = null)

/** Lista din care se alege unul: un card, cu bifa la cel ales. */
@Composable
fun <T> ChoiceGroup(
    choices: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
    leading: (@Composable (T) -> Unit)? = null,
) {
    GroupedList(modifier = Modifier.selectableGroup()) {
        choices.forEachIndexed { index, choice ->
            if (index > 0) RowDivider(inset = leading != null)
            ChoiceRow(
                selected = choice.value == selected,
                title = choice.title,
                detail = choice.detail,
                onClick = { onSelect(choice.value) },
                enabled = enabled,
                leading = leading?.let { show -> { show(choice.value) } },
            )
        }
    }
}

@Composable
private fun ChoiceRow(
    selected: Boolean,
    title: String,
    detail: String?,
    onClick: () -> Unit,
    enabled: Boolean,
    leading: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = SemanticsRole.RadioButton, onClick = onClick)
            .heightIn(min = LocalVatraStyle.current.rowHeight)
            .padding(horizontal = VatraDimens.Gap, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) SecondaryText(detail)
        }
        Icon(
            painterResource(if (selected) R.drawable.ic_check_circle_fill else R.drawable.ic_circle),
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else VatraColors.Outline,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Text de rang doi: explicații, ore, detalii. */
@Composable
fun SecondaryText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** Nota mică de sub un grup, ca în Setări pe iPhone. */
@Composable
fun SectionNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/** O listă cu puncte; rândul al doilea al unei idei rămâne aliniat cu textul, nu cu punctul. */
@Composable
fun Bullets(lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Text(line, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Pictograma mare din capul unui pas sau al unei explicații. */
@Composable
fun HeroIcon(@DrawableRes icon: Int) {
    Box(
        modifier = Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(38.dp))
    }
}

/** „Pasul 1 din 3”, cu câte o liniuță pe pas. */
@Composable
fun StepHeader(step: Int, count: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(count) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(if (index < step) MaterialTheme.colorScheme.primary else VatraColors.Separator),
                )
            }
        }
        SecondaryText("Pasul $step din $count")
    }
}

/** O explicație lungă, închisă la început: cine vrea, o deschide. Nu ascundeți aici ceva ce omul trebuie să afle. */
@Composable
fun Expandable(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    GroupedList {
        ListRow(
            title = title,
            onClick = { open = !open },
            modifier = Modifier.semantics { stateDescription = if (open) "deschis" else "închis" },
            trailing = {
                Icon(
                    painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = VatraColors.Outline,
                    modifier = Modifier.size(24.dp).rotate(if (open) 180f else 0f),
                )
            },
        )
        if (open) {
            Column(
                modifier = Modifier.padding(horizontal = VatraDimens.Gap).padding(bottom = VatraDimens.Gap),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

/** Întrebarea dinaintea unei acțiuni care nu se desface ușor. [destructive]: se șterge sau se oprește ceva. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) {
                Text(
                    confirm,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț", style = MaterialTheme.typography.labelLarge) } },
    )
}
