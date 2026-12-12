package ro.vatra.app.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.launch
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.VatraScreen

/** „Creez o familie nouă”: numele familiei și numele meu → `POST /families`; cel care creează e adult. */
@Composable
fun CreateFamilyStep(onCreated: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var familyName by rememberSaveable { mutableStateOf("") }
    var myName by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (!loading) {
            scope.launch {
                loading = true
                error = createFamily(context, familyName, myName)
                loading = false
                if (error == null) onCreated()
            }
        }
    }

    VatraScreen(title = "Creez o familie nouă", onBack = if (loading) null else onBack) {
        Text(
            "Tu vei fi adultul familiei: îi inviți pe ceilalți, fiecare pe telefonul lui.",
            style = MaterialTheme.typography.bodyLarge,
        )
        NameField(value = familyName, label = "Numele familiei (de exemplu, Familia Pop)", imeAction = ImeAction.Next) {
            familyName = it
            error = null
        }
        NameField(value = myName, label = "Numele tău", imeAction = ImeAction.Done) {
            myName = it
            error = null
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (loading) {
            LoadingBlock("Creez familia…")
        } else {
            BigButton(text = "Creează familia", onClick = submit, enabled = familyName.isNotBlank() && myName.isNotBlank())
        }
    }
}

@Composable
private fun NameField(value: String, label: String, imeAction: ImeAction, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(NAME_MAX_LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth(),
    )
}
