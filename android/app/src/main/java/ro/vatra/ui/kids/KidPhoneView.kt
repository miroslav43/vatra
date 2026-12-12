package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.R
import ro.vatra.core.model.AppState
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.Decision
import ro.vatra.core.model.KidAppOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.core.model.MESSAGES_CONSENT_VERSION
import ro.vatra.core.model.PhoneMessagesUpdate
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Telefonul trimite rar ceva nou, iar lista de aplicații e lungă: nu se citește la 10 secunde, ca restul. */
internal const val PHONE_REFRESH_MS = 60_000L

private enum class PhonePage { APPS, MESSAGES, SOCIAL }

/** Ce se poate face din „Telefonul copilului”. */
class KidPhoneActions(
    val onDecide: (KidAppOut, Decision) -> Unit,
    val onOpenMessages: () -> Unit,
    val onOpenSocial: () -> Unit,
    val onOpenAgent: () -> Unit,
)

/**
 * „Telefonul copilului”: ce merge pe el, aplicațiile și minutele lor, verificarea mesajelor și sfaturile pentru
 * rețelele sociale. Părintele oprește sau lasă o aplicație cu aceeași decizie ca la un video.
 */
@Composable
fun KidPhoneView(kid: KidOut, onOpenAgent: () -> Unit, onBack: () -> Unit) {
    var phone by remember { mutableStateOf<KidPhoneOut?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf(PhonePage.APPS) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("telefonul copilului") { this.phone(kid.id) }) {
            is UiResult.Ok -> {
                phone = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    KidsRefresh(key = kid.id, intervalMs = PHONE_REFRESH_MS, block = reload)
    // Stau aici, nu în pagini: un „Înapoi” apăsat repede nu întrerupe cererea pornită.
    val appActions = rememberKidActions(reload)
    val messageActions = rememberKidActions(reload)

    val toApps = { page = PhonePage.APPS }
    if (page != PhonePage.APPS) BackHandler(onBack = toApps)
    when (page) {
        PhonePage.APPS -> KidPhoneContent(
            kid = kid,
            phone = phone,
            error = error,
            state = appActions,
            onBack = onBack,
            actions = KidPhoneActions(
                onDecide = { app, decision ->
                    appActions.run(KidPhoneTexts.decided(app, decision), {
                        kidCall("decizia") { approve(kid.id, ApprovalCreate(TargetKind.APP, app.item.target, decision)) }
                    })
                },
                onOpenMessages = { page = PhonePage.MESSAGES },
                onOpenSocial = { page = PhonePage.SOCIAL },
                onOpenAgent = onOpenAgent,
            ),
        )
        PhonePage.MESSAGES -> KidPhoneMessagesContent(phone, error, messageActions, onBack = toApps) { on ->
            val done = if (on) "Am pornit verificarea mesajelor." else "Am oprit verificarea mesajelor."
            messageActions.run(done, {
                kidCall("verificarea mesajelor") {
                    updatePhoneMessages(kid.id, PhoneMessagesUpdate(on, MESSAGES_CONSENT_VERSION))
                }
            }) { phone = it }
        }
        PhonePage.SOCIAL -> KidSocialGuide(onBack = toApps)
    }
}

@Composable
fun KidPhoneContent(
    kid: KidOut,
    phone: KidPhoneOut?,
    error: String?,
    state: KidActions,
    onBack: () -> Unit,
    actions: KidPhoneActions,
) {
    var asked by remember { mutableStateOf<KidAppOut?>(null) }
    val chosen = asked
    if (chosen != null && phone != null) {
        AppDialog(chosen, phone, onDecide = actions.onDecide, onDismiss = { asked = null })
    }
    RefusedDialog(state)

    VatraScreen(title = "Telefonul copilului", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(state)
        if (phone == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        val connected = phone.phones.isNotEmpty()
        if (!connected) NoPhone(kid)
        phone.phones.forEach { PhoneStatusCard(it, phone.messagesEnabled) }
        if (connected && !kid.agentEnabled) AgentOffCard(actions.onOpenAgent)

        val check = phone.apps.filter { it.state == AppState.CHECK }
        if (check.isNotEmpty()) {
            SectionTitle("De verificat de tine")
            SectionNote("Vatra nu e sigură. Până hotărăști tu, copilul le poate deschide.")
            check.forEach { app -> AppCheckCard(app, state.busy) { decision -> actions.onDecide(app, decision) } }
        }
        val blocked = phone.apps.filter { it.state == AppState.BLOCKED }
        if (blocked.isNotEmpty()) {
            SectionTitle("Oprite")
            BlockedApps(blocked, state.busy, onAllow = { actions.onDecide(it, Decision.ALLOW) })
        }
        if (connected) MostUsedApps(phone.apps, state.busy, onOpen = { asked = it })
        GroupedList {
            MenuRow(
                "Mesaje periculoase",
                R.drawable.ic_chat,
                actions.onOpenMessages,
                detail = KidPhoneTexts.messagesDetail(phone),
            )
            RowDivider()
            MenuRow(
                "Cum îl protejezi pe Instagram și Facebook",
                R.drawable.ic_group,
                actions.onOpenSocial,
                tint = VatraColors.AccentMinor,
            )
        }
        if (phone.apps.isNotEmpty()) AllApps(phone.apps, state.busy, onOpen = { asked = it })
    }
}

@Composable
private fun AgentOffCard(onOpenAgent: () -> Unit) {
    InfoCard {
        Text(
            "Vatra nu verifică singură aplicațiile cât e oprit „Agentul familiei”. Le poți opri tu, de aici.",
            style = MaterialTheme.typography.bodyLarge,
        )
        SecondaryButton("Deschide „Agentul familiei”", onClick = onOpenAgent)
    }
}

/** Aceeași apăsare oprește o aplicație deschisă și o lasă pe una oprită. */
@Composable
private fun AppDialog(
    app: KidAppOut,
    phone: KidPhoneOut,
    onDecide: (KidAppOut, Decision) -> Unit,
    onDismiss: () -> Unit,
) {
    val stopped = app.state == AppState.BLOCKED
    ConfirmDialog(
        title = if (stopped) "Lași „${app.item.title}”?" else "Oprești „${app.item.title}”?",
        text = if (stopped) "Copilul o poate deschide din nou." else KidPhoneTexts.stopText(phone),
        confirm = if (stopped) "Lasă" else "Oprește",
        onConfirm = { onDecide(app, if (stopped) Decision.ALLOW else Decision.DENY) },
        onDismiss = onDismiss,
        destructive = !stopped,
    )
}

/**
 * Refuzul serverului (de exemplu, la o aplicație fără de care telefonul nu merge). Mesajul de sus nu se vede când
 * lista e derulată, iar părintele ar crede că aplicația e oprită.
 */
@Composable
private fun RefusedDialog(state: KidActions) {
    var closed by remember(state.error) { mutableStateOf(false) }
    val message = state.error
    if (message == null || closed) return
    AlertDialog(
        onDismissRequest = { closed = true },
        title = { Text("Nu a mers", style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton(onClick = { closed = true }) { Text("Închide", style = MaterialTheme.typography.labelLarge) }
        },
    )
}
