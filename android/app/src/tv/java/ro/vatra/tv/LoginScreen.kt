package ro.vatra.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.PASSWORD_MAX_LENGTH
import ro.vatra.core.model.USERNAME_MAX_LENGTH

/**
 * „Intră cu contul copilului”: numele și parola puse de părinte. Câmpurile se scriu cu tastatura televizorului
 * (OK pe un câmp o deschide). Textul rămâne doar în acest ecran: nu se salvează și dispare când ecranul se închide.
 */
@Composable
fun LoginScreen(login: TvLogin) {
    BackHandler(onBack = login::hide)
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val nameField = remember { FocusRequester() }
    FocusOnStart(nameField)
    val submit = { login.submit(name, password) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(TvDimens.Gap, Alignment.CenterVertically),
    ) {
        Text("Intră cu contul tău", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Scrie numele și parola pe care ți le-a făcut un părinte în Vatra. " +
                "Dacă nu le știi, cere-i să ți le spună. Apasă OK pe un câmp ca să scrii.",
            style = MaterialTheme.typography.bodyLarge,
            color = TvColors.TextSoft,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(USERNAME_MAX_LENGTH) },
            label = { Text("Numele de utilizator") },
            textStyle = MaterialTheme.typography.bodyLarge,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth().focusRequester(nameField),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(PASSWORD_MAX_LENGTH) },
            label = { Text("Parola") },
            textStyle = MaterialTheme.typography.bodyLarge,
            singleLine = true,
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        TvNote(login.problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap), modifier = Modifier.padding(4.dp)) {
            TvButton(if (login.busy) "Se verifică…" else "Intră", submit, primary = true, enabled = !login.busy)
            TvButton(if (shown) "Ascunde parola" else "Arată parola", { shown = !shown })
            TvButton("Înapoi la cod", login::hide)
        }
    }
}
