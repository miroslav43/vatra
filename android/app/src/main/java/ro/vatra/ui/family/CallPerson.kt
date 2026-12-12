package ro.vatra.ui.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.PersonRef
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.openDialer

/** Apelul către un om din familie: numărul salvat pe telefon, iar dacă lipsește, îl cere întâi. */
class PersonCaller internal constructor(private val onCall: (PersonRef) -> Unit) {
    fun call(person: PersonRef) = onCall(person)
}

/** Puneți-l în ecran, unde trebuie să apară eroarea; dialogul pentru număr apare singur peste ecran. */
@Composable
fun rememberPersonCaller(): PersonCaller {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askFor by remember { mutableStateOf<PersonRef?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val dial: (String) -> Unit = { phone -> error = if (openDialer(context, phone)) null else NO_DIALER_MESSAGE }

    error?.let { MessageBox(it, MessageKind.ERROR) }
    askFor?.let { person ->
        PhoneDialog(
            personName = person.displayName,
            memberId = person.id,
            onDismiss = { askFor = null },
            onSaved = { phone ->
                askFor = null
                dial(phone)
            },
        )
    }
    return remember {
        PersonCaller { person ->
            scope.launch {
                val phone = Session.phone(person.id)
                if (phone != null) dial(phone) else askFor = person
            }
        }
    }
}
