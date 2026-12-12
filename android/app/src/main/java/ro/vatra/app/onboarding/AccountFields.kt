package ro.vatra.app.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.PASSWORD_MAX_LENGTH
import ro.vatra.core.model.PASSWORD_MIN_LENGTH
import ro.vatra.core.model.USERNAME_MAX_LENGTH
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraField

/*
 * Câmpurile comune ale ecranelor de cont: numele de utilizator, parola (cu „Arată parola”) și o bifă.
 * Valorile se țin cu `remember`, niciodată cu `rememberSaveable`: parolele nu ajung în starea salvată a activității.
 */

/** Numele de utilizator: fără spații, fără majuscule din tastatură, fără corectură. */
@Composable
fun UsernameField(
    value: String,
    onChange: (String) -> Unit,
    imeAction: ImeAction = ImeAction.Next,
    label: String = "Numele de utilizator",
) {
    VatraField(
        value = value,
        onValueChange = { onChange(it.filterNot { char -> char.isWhitespace() }.take(USERNAME_MAX_LENGTH)) },
        label = label,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            keyboardType = KeyboardType.Ascii,
            autoCorrectEnabled = false,
            imeAction = imeAction,
        ),
    )
}

/** Parola, ascunsă sau arătată după [shown]. [onDone] se cheamă la „Gata” de pe tastatură. */
@Composable
fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    shown: Boolean,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
) {
    VatraField(
        value = value,
        onValueChange = { onChange(it.take(PASSWORD_MAX_LENGTH)) },
        label = label,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction,
        ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
    )
}

@Composable
fun ShowPasswordLink(shown: Boolean, onToggle: () -> Unit) {
    SmallLink(if (shown) "Ascunde parola" else "Arată parola", onClick = onToggle)
}

/** Un rând cu bifă într-un card; se apasă tot rândul. */
@Composable
fun TickRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    GroupedList {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, enabled = enabled, role = SemanticsRole.Checkbox, onValueChange = onChange)
                .heightIn(min = VatraDimens.ButtonHeight)
                .padding(VatraDimens.Gap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
    }
}

/** Verificările de pe telefon, înainte de server. @return null dacă parola și repetarea ei sunt bune. */
fun passwordProblem(password: String, repeat: String): String? = when {
    password.length < PASSWORD_MIN_LENGTH -> "Parola are nevoie de cel puțin $PASSWORD_MIN_LENGTH caractere."
    password != repeat -> "Cele două parole nu sunt la fel."
    else -> null
}
