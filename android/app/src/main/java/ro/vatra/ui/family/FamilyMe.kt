package ro.vatra.ui.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraField

/** Ce face omul cu profilul lui, din „Familia mea”. */
class MyProfileActions(
    val onRename: (String) -> Unit = {},
    val onBecomeElder: () -> Unit = {},
    val onLeave: () -> Unit = {},
)

/**
 * „Eu”: numele meu, trecerea pe rolul de bunic sau bunică (doar pentru un adult) și „Ies din familie”. Nu se arată
 * unui copil: pe el îl administrează tutorele. Fiecare schimbare mare cere o confirmare clară.
 */
@Composable
fun MyProfileSection(me: MemberOut, actions: MyProfileActions) {
    var renaming by remember { mutableStateOf(false) }
    var askElder by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }

    SectionTitle("Eu")
    GroupedList {
        ListRow(
            title = "Numele meu",
            detail = me.displayName,
            onClick = { renaming = true },
            leading = { IconTile(R.drawable.ic_face) },
        )
        if (me.role == Role.ADULT) {
            RowDivider()
            ListRow(
                title = "Trec pe rolul de bunic/bunică",
                detail = "Primești avertizări și ai „Ajutor acum”. Nu mai poți invita oameni.",
                onClick = { askElder = true },
                leading = { IconTile(R.drawable.ic_group) },
            )
        }
        RowDivider()
        ListRow(
            title = "Ies din familie",
            titleColor = VatraColors.Danger,
            onClick = { askLeave = true },
            leading = { IconTile(R.drawable.ic_close, VatraColors.Danger) },
        )
    }
    if (me.role == Role.ELDER) SectionNote("Rolul de adult ți-l poate da un adult din familie, din „Familia mea”.")

    if (renaming) {
        RenameDialog(
            current = me.displayName,
            onSave = actions.onRename,
            onDismiss = { renaming = false },
        )
    }
    if (askElder) {
        ConfirmDialog(
            title = "Treci pe rolul de bunic/bunică?",
            text = "Nu mai poți invita oameni și nu mai poți fi tutorele unui copil. Nu merge dacă ești tutore sau " +
                "singurul adult din familie. Rolul de adult ți-l dă la loc un alt adult.",
            confirm = "Da, trec",
            onConfirm = actions.onBecomeElder,
            onDismiss = { askElder = false },
        )
    }
    if (askLeave) {
        ConfirmDialog(
            title = "Ieși din familie?",
            text = "Ți se șterg profilul și contul, iar pe telefonul acesta nu rămâne nimic al tău. Ca să revii, ai " +
                "nevoie de o invitație nouă. Nu merge dacă un copil ar rămâne fără tutore sau familia fără adult.",
            confirm = "Ies din familie",
            destructive = true,
            onConfirm = actions.onLeave,
            onDismiss = { askLeave = false },
        )
    }
}

@Composable
private fun RenameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Numele meu", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Așa te văd ceilalți din familie.", style = MaterialTheme.typography.bodyLarge)
                VatraField(
                    value = name,
                    onValueChange = { name = it.take(NAME_MAX_LENGTH) },
                    label = "Numele tău",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && name.trim() != current,
                onClick = {
                    onDismiss()
                    onSave(name.trim())
                },
            ) { Text("Salvează", style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Renunț", style = MaterialTheme.typography.labelLarge) }
        },
    )
}
