package ro.vatra.ui.elder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.core.model.PersonRef
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.EMERGENCY_NUMBER
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.openDialer

/** Un contact de încredere: omul de sprijin și numărul lui salvat local (poate lipsi). */
data class TrustedContact(val person: PersonRef, val phone: String?)

/** Oamenii de sprijin, în ordinea de prioritate, cu numerele din DataStore. Fără rețea. */
suspend fun loadTrustedContacts(): List<TrustedContact> =
    Session.helpers().map { person -> TrustedContact(person, Session.phone(person.id)) }

/**
 * Contactele cu apel direct (ACTION_DIAL). Pentru un contact fără număr, butonul cere numărul,
 * îl salvează local și deschide imediat formarea lui. La final, mereu, 112.
 */
@Composable
fun TrustedContactsList(contacts: List<TrustedContact>, onContactsChanged: (List<TrustedContact>) -> Unit) {
    val context = LocalContext.current
    var askingFor by remember { mutableStateOf<TrustedContact?>(null) }
    var dialError by remember { mutableStateOf<String?>(null) }
    val dial: (String) -> Unit = { phone -> dialError = if (openDialer(context, phone)) null else NO_DIALER_MESSAGE }

    if (contacts.isEmpty()) {
        Text(
            "Nu ai încă oameni de sprijin în Vatra. Dacă e o urgență, sună la $EMERGENCY_NUMBER.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    contacts.forEach { contact ->
        val phone = contact.phone
        if (phone != null) {
            BigButton(text = "Sună pe ${contact.person.displayName}", color = VatraColors.Safe, icon = R.drawable.ic_call_fill, onClick = { dial(phone) })
        } else {
            SecondaryButton(
                text = "Scrie numărul ${RomanianNames.genitive(contact.person.displayName)}",
                onClick = { askingFor = contact },
            )
        }
    }
    SecondaryButton(text = "Sună la $EMERGENCY_NUMBER", onClick = { dial(EMERGENCY_NUMBER) })
    dialError?.let { MessageBox(it, MessageKind.ERROR) }

    askingFor?.let { contact ->
        PhoneDialog(
            personName = contact.person.displayName,
            memberId = contact.person.id,
            onDismiss = { askingFor = null },
            onSaved = { phone ->
                askingFor = null
                onContactsChanged(
                    contacts.map { if (it.person.id == contact.person.id) it.copy(phone = phone) else it },
                )
                dial(phone)
            },
        )
    }
}
