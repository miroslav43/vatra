package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.core.model.KidAlertOut
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.TierAdviceAnswer
import ro.vatra.core.model.TierAdviceOut
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.ScreenTitle
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Cât se așteaptă un TV sau o extensie care tocmai a primit codul. */
private const val DEVICES_POLL_MS = 4_000L

enum class KidSection { HOME, DEVICES, ACCOUNT, NOTICE, APPROVALS, HISTORY, PROFILE, DECISIONS, AGENT, SETTINGS, PHONE }

/**
 * Ecranul unui copil: pe prima pagină, ce așteaptă un răspuns (alerte, cereri, propunerea de treaptă); restul
 * (dispozitive, listă, istoric, profiluri, agentul, setări, telefonul) în secțiuni, cu „Înapoi” la prima pagină.
 */
@Composable
fun KidScreen(nav: NavController, kidId: String) {
    var kid by remember { mutableStateOf<KidOut?>(null) }
    var requests by remember { mutableStateOf<List<KidRequestOut>?>(null) }
    var alerts by remember { mutableStateOf<List<KidAlertOut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var gone by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(KidSection.HOME) }
    var heavyHistory by rememberSaveable { mutableStateOf(false) }   // istoricul deschis din profil: doar temele grele

    val reload: suspend () -> Unit = {
        var failed: String? = null
        when (val result = loadKids()) {
            is UiResult.Ok -> {
                val found = result.value.kids.firstOrNull { it.id == kidId }
                if (found != null) kid = found
                gone = found == null
            }
            is UiResult.Error -> failed = result.message
        }
        if (section == KidSection.HOME && !gone && failed == null) {
            when (val result = kidCall("cererile") { this.requests(kidId) }) {
                is UiResult.Ok -> requests = result.value
                is UiResult.Error -> failed = result.message
            }
            when (val result = kidCall("alertele") { this.alerts(kidId) }) {
                is UiResult.Ok -> alerts = result.value
                is UiResult.Error -> failed = result.message
            }
        }
        error = failed
    }
    KidsRefresh(
        key = section,
        intervalMs = if (section == KidSection.DEVICES) DEVICES_POLL_MS else KIDS_POLL_MS,
        block = reload,
    )
    val actions = rememberKidActions(reload)

    // Separat de rest: o eroare aici lasă doar rândul din meniu fără detaliu.
    var phone by remember { mutableStateOf<KidPhoneOut?>(null) }
    KidsRefresh(key = kidId, enabled = section == KidSection.HOME, intervalMs = PHONE_REFRESH_MS) {
        (kidCall("telefonul copilului") { this.phone(kidId) } as? UiResult.Ok)?.let { phone = it.value }
    }

    val current = kid
    if (gone || current == null) {
        VatraScreen(title = null, onBack = { nav.popBackStack() }) {
            when {
                gone -> Text("Nu mai ești tutore pentru acest copil.", style = MaterialTheme.typography.bodyLarge)
                error == null -> LoadingBlock()
            }
            error?.let { MessageBox(it, MessageKind.ERROR) }
        }
        return
    }

    val back = { section = KidSection.HOME }
    if (section != KidSection.HOME) BackHandler(onBack = back)
    when (section) {
        KidSection.HOME -> KidHomeContent(
            kid = current,
            requests = requests,
            alerts = alerts.orEmpty(),
            error = error,
            actions = actions,
            onBack = { nav.popBackStack() },
            onSection = {
                if (it == KidSection.HISTORY) heavyHistory = false   // de pe prima pagină: tot istoricul
                section = it
            },
            phone = phone,
        )
        KidSection.DEVICES -> KidDevicesView(current, reload, back)
        KidSection.ACCOUNT -> KidAccountView(current, reload, back)
        KidSection.NOTICE -> KidNoticeView(current, back)
        KidSection.APPROVALS -> KidApprovalsView(current, back)
        KidSection.HISTORY -> KidHistoryView(current, back, heavyOnly = heavyHistory)
        KidSection.PROFILE -> KidProfileView(current, back, onHeavySearches = {
            heavyHistory = true
            section = KidSection.HISTORY
        })
        KidSection.DECISIONS -> KidDecisionsView(current, reload, back)
        KidSection.AGENT -> KidAgentView(current, reload, onWriteProfile = { section = KidSection.PROFILE }, onBack = back)
        KidSection.SETTINGS -> KidSettingsView(current, reload, onLeave = { nav.popBackStack() }, onBack = back)
        KidSection.PHONE -> KidPhoneView(current, onOpenAgent = { section = KidSection.AGENT }, onBack = back)
    }
}

@Composable
fun KidHomeContent(
    kid: KidOut,
    requests: List<KidRequestOut>?,
    alerts: List<KidAlertOut>,
    error: String?,
    actions: KidActions,
    onBack: () -> Unit,
    onSection: (KidSection) -> Unit,
    phone: KidPhoneOut? = null,
) {
    VatraScreen(title = null, onBack = onBack) {
        KidHeader(kid)
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        AlertsBlock(
            alerts = alerts,
            busy = actions.busy,
            onSeen = { actions.run(null, { kidCall("alertele citite") { alertsSeen(kid.id) } }) },
        )
        requests.orEmpty().forEach { request ->
            RequestCard(kid.displayName, request, actions.busy) { answer, message ->
                actions.run(message, { kidCall("răspunsul la cerere") { answerRequest(kid.id, request.id, answer) } })
            }
        }
        kid.tierAdvice?.let { advice ->
            TierAdviceCard(advice, actions.busy) { accept ->
                val message = if (accept) "Am trecut la treapta ${advice.toTier}." else "Bine, rămâne cum e."
                actions.run(message, {
                    kidCall("propunerea de treaptă") { answerTierAdvice(kid.id, advice.id, TierAdviceAnswer(accept)) }
                })
            }
        }
        AppsToCheckCard(phone, onOpen = { onSection(KidSection.PHONE) })
        InfoCard {
            WatchTime(kid)
            KidWarnings(kid)
        }
        if (requests?.isEmpty() == true) SectionNote("Nicio cerere acum.")
        KidMenu(kid, phone, onSection)
    }
}

@Composable
private fun KidHeader(kid: KidOut) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(kid.displayName, kid.id, size = 64.dp)
        Column(modifier = Modifier.weight(1f)) {
            ScreenTitle(kid.displayName)
            SecondaryText(KidTexts.tierTitle(kid.tier))
        }
    }
}

@Composable
private fun KidMenu(kid: KidOut, phone: KidPhoneOut?, onSection: (KidSection) -> Unit) {
    val devices = kid.devices.count { it.kind != KidDeviceKind.PHONE && KidTexts.deviceProblem(it) == null }
    GroupedList {
        MenuRow(
            "Profilul ${RomanianNames.genitive(kid.displayName)}",
            R.drawable.ic_visibility,
            { onSection(KidSection.PROFILE) },
            tint = VatraColors.AccentMinor,
        )
        RowDivider()
        MenuRow(
            "Ce a hotărât Vatra",
            R.drawable.ic_chat,
            { onSection(KidSection.DECISIONS) },
            detail = if (kid.unseenActions > 0) KidTexts.newDecisions(kid.unseenActions).replaceFirstChar(Char::uppercase) else null,
        )
        RowDivider()
        MenuRow(
            "Agentul familiei",
            R.drawable.ic_group,
            { onSection(KidSection.AGENT) },
            detail = if (kid.agentEnabled) "Pornit" else "Oprit",
        )
        RowDivider()
        MenuRow("Istoric", R.drawable.ic_history, { onSection(KidSection.HISTORY) }, tint = VatraColors.InkSecondary)
        RowDivider()
        MenuRow("Aprobat și blocat", R.drawable.ic_check_circle, { onSection(KidSection.APPROVALS) }, tint = VatraColors.Safe)
        RowDivider()
        MenuRow(
            "Televizor și browser",
            R.drawable.ic_tv,
            { onSection(KidSection.DEVICES) },
            detail = if (devices == 0) "Nimic conectat" else if (devices == 1) "Un dispozitiv conectat" else "$devices dispozitive conectate",
        )
        RowDivider()
        MenuRow(
            "Contul ${RomanianNames.genitive(kid.displayName)}",
            R.drawable.ic_lock,
            { onSection(KidSection.ACCOUNT) },
            detail = kid.accountUsername ?: "Încă nu are cont",
        )
        RowDivider()
        MenuRow("Ce i se spune copilului", R.drawable.ic_info, { onSection(KidSection.NOTICE) })
        RowDivider()
        MenuRow("Setări și tutori", R.drawable.ic_settings, { onSection(KidSection.SETTINGS) }, tint = VatraColors.InkSecondary)
        RowDivider()
        MenuRow(
            "Telefonul copilului",
            R.drawable.ic_shield,
            { onSection(KidSection.PHONE) },
            detail = KidPhoneTexts.menuDetail(phone),
        )
    }
}

@Composable
private fun TierAdviceCard(advice: TierAdviceOut, busy: Boolean, onAnswer: (Boolean) -> Unit) {
    InfoCard {
        SecondaryText("O propunere")
        Text(KidTexts.tierTitle(advice.toTier), style = MaterialTheme.typography.titleLarge)
        Text(advice.reason, style = MaterialTheme.typography.bodyLarge)
        SecondaryText(KidTexts.tierDetail(advice.toTier))
        BigButton("Da", enabled = !busy, onClick = { onAnswer(true) })
        SecondaryButton("Nu acum", enabled = !busy, onClick = { onAnswer(false) })
    }
}
