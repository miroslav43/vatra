package ro.vatra.app.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.PersonRef
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PhoneField
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

/**
 * Numerele de telefon ale unor persoane din familie, salvate DOAR local (Session.setPhone).
 * Un câmp gol se sare; „Mai târziu” trece mai departe fără să salveze.
 */
@Composable
fun PhoneNumbersStep(
    title: String,
    explanation: String,
    people: List<PersonRef>,
    onNext: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var phones by remember { mutableStateOf(emptyMap<String, String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(people) {
        val saved = people.associate { person -> person.id to Session.phone(person.id).orEmpty() }
        phones = saved + phones.filterValues { it.isNotEmpty() }
    }

    VatraScreen(title = title) {
        Text(explanation, style = MaterialTheme.typography.bodyLarge)
        people.forEach { person ->
            PhoneField(
                value = phones[person.id].orEmpty(),
                onValueChange = { value ->
                    phones = phones + (person.id to value)
                    error = null
                },
                label = person.displayName,
            )
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        BigButton(
            text = "Mai departe",
            enabled = !saving,
            onClick = {
                scope.launch {
                    saving = true
                    error = savePhones(people, phones)
                    saving = false
                    if (error == null) onNext()
                }
            },
        )
        SecondaryButton(text = "Mai târziu", onClick = onNext, enabled = !saving)
    }
}
