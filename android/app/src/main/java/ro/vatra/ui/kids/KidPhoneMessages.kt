package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.R
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/**
 * „Mesaje periculoase”: acordul tutorelui, separat de acordul pentru zona copilului, fiindcă aici se citesc notificări.
 * Ce face și ce nu poate se văd mereu, și după pornire. Se pornește doar cu bifa; se oprește dintr-o apăsare.
 */
@Composable
fun KidPhoneMessagesContent(
    phone: KidPhoneOut?,
    error: String?,
    actions: KidActions,
    onBack: () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    // După pornire sau oprire ecranul o ia de sus, unde scrie ce s-a schimbat.
    key(phone?.messagesEnabled) {
        VatraScreen(title = "Mesaje periculoase", onBack = onBack) {
            error?.let { MessageBox(it, MessageKind.ERROR) }
            actions.notice?.let { MessageBox(it, MessageKind.SUCCESS) }
            if (phone == null) {
                if (error == null) LoadingBlock()
                return@VatraScreen
            }
            if (phone.messagesEnabled) {
                actions.error?.let { MessageBox(it, MessageKind.ERROR) }
                MessagesOn(phone, actions.busy, onStop = { onChange(false) })
            } else {
                Text(KidPhoneTexts.MESSAGES_INTRO, style = MaterialTheme.typography.bodyLarge)
            }
            SectionTitle("Ce face")
            InfoCard { Bullets(KidPhoneTexts.MESSAGES_DOES) }
            SectionTitle("Ce nu vede")
            InfoCard { Bullets(KidPhoneTexts.MESSAGES_CANNOT) }
            SectionNote(KidPhoneTexts.MESSAGES_LIMITS)
            if (!phone.messagesEnabled) MessagesConsent(actions, onStart = { onChange(true) })
        }
    }
}

@Composable
private fun MessagesOn(phone: KidPhoneOut, busy: Boolean, onStop: () -> Unit) {
    val problem = KidPhoneTexts.messagesProblem(phone)
    InfoCard(color = if (problem == null) VatraColors.Paper else VatraColors.EmberContainer) {
        if (problem == null) {
            StatusPill("Pornit", VatraColors.Safe, VatraColors.SafeContainer, R.drawable.ic_check_circle)
        } else {
            ProblemRow("$problem. Acum nu se verifică nimic acolo.")
            if (phone.phones.isNotEmpty()) Text(KidPhoneTexts.TURN_ON_TOGETHER, style = MaterialTheme.typography.bodyLarge)
        }
        SecondaryButton("Oprește verificarea", enabled = !busy, onClick = onStop)
    }
}

/** Eroarea stă lângă buton: de sus nu s-ar vedea, iar părintele ar crede că verificarea a pornit. */
@Composable
private fun MessagesConsent(actions: KidActions, onStart: () -> Unit) {
    var agreed by rememberSaveable { mutableStateOf(false) }
    GroupedList {
        CheckRow("Am citit și sunt de acord.", checked = agreed, enabled = !actions.busy, onChange = { agreed = it })
    }
    actions.error?.let { MessageBox(it, MessageKind.ERROR) }
    BigButton(
        text = if (actions.busy) "Se pornește…" else "Pornește verificarea",
        enabled = agreed && !actions.busy,
        onClick = onStart,
    )
}
