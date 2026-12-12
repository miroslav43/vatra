package ro.vatra.app.onboarding

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.VatraScreen

/** Codul de invitație primit de la familie. */
@Composable
fun InviteCodeStep(onAccepted: () -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (!loading) {
            scope.launch {
                loading = true
                error = acceptInvite(context, code)
                loading = false
                if (error == null) onAccepted()
            }
        }
    }

    VatraScreen(title = "Am un cod de invitație", onBack = if (loading) null else onBack) {
        Text(
            "Scrie codul de invitație primit de la familie.",
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(
            value = code,
            onValueChange = { code = normalizeInviteCode(it); error = null },
            label = { Text("Codul de invitație") },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (loading) {
            LoadingBlock("Intru în familie…")
        } else {
            BigButton(text = "Intră în familie", onClick = submit, enabled = code.isNotBlank())
        }
    }
}
