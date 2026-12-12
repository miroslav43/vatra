package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import ro.vatra.core.model.KidAlertOut
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.TierAdviceAnswer
import ro.vatra.core.model.TierAdviceOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Cât se așteaptă un TV sau o extensie care tocmai a primit codul. */
private const val DEVICES_POLL_MS = 4_000L

private enum class KidSection { HOME, DEVICES, APPROVALS, HISTORY, PROFILE, SETTINGS }

/**
 * Ecranul unui copil: pe prima pagină, ce așteaptă un răspuns (alerte, cereri, propunerea de treaptă); restul
 * (dispozitive, listă, istoric, profil, setări) în secțiuni, cu „Înapoi” la prima pagină.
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
        KidSection.HOME -> VatraScreen(title = current.displayName, onBack = { nav.popBackStack() }) {
            error?.let { MessageBox(it, MessageKind.ERROR) }
            ActionMessages(actions)
            KidSummary(current)
            AlertsBlock(
                alerts = alerts.orEmpty(),
                busy = actions.busy,
                onSeen = { actions.run(null, { kidCall("alertele citite") { alertsSeen(kidId) } }) },
            )
            requests.orEmpty().forEach { request ->
                RequestCard(current.displayName, request, actions.busy) { answer, message ->
                    actions.run(message, { kidCall("răspunsul la cerere") { answerRequest(kidId, request.id, answer) } })
                }
            }
            if (requests?.isEmpty() == true) {
                Text("Nicio cerere acum.", style = MaterialTheme.typography.bodyLarge)
            }
            current.tierAdvice?.let { advice ->
                TierAdviceCard(advice, actions.busy) { accept ->
                    val message = if (accept) "Am trecut la treapta ${advice.toTier}." else "Bine, rămâne cum e."
                    actions.run(message, {
                        kidCall("propunerea de treaptă") { answerTierAdvice(kidId, advice.id, TierAdviceAnswer(accept)) }
                    })
                }
            }
            SecondaryButton("Profilul săptămânii", onClick = { section = KidSection.PROFILE })
            SecondaryButton("Istoric", onClick = {
                heavyHistory = false
                section = KidSection.HISTORY
            })
            SecondaryButton("Aprobat și blocat", onClick = { section = KidSection.APPROVALS })
            SecondaryButton("Televizor și browser", onClick = { section = KidSection.DEVICES })
            SecondaryButton("Setări și tutori", onClick = { section = KidSection.SETTINGS })
        }
        KidSection.DEVICES -> KidDevicesView(current, reload, back)
        KidSection.APPROVALS -> KidApprovalsView(current, back)
        KidSection.HISTORY -> KidHistoryView(current, back, heavyOnly = heavyHistory)
        KidSection.PROFILE -> KidProfileView(current, back, onHeavySearches = {
            heavyHistory = true
            section = KidSection.HISTORY
        })
        KidSection.SETTINGS -> KidSettingsView(current, reload, onLeave = { nav.popBackStack() }, onBack = back)
    }
}

@Composable
private fun KidSummary(kid: KidOut) {
    InfoCard {
        Text(KidTexts.today(kid), style = MaterialTheme.typography.titleMedium)
        Text(KidTexts.tierTitle(kid.tier), style = MaterialTheme.typography.bodyMedium)
        if (!kid.noticeSeen) Text(NOTICE_WAITING, style = MaterialTheme.typography.bodyMedium)
        if (kid.devices.none { it.kind != KidDeviceKind.PHONE }) {
            Text("Conectează un televizor sau un browser ca să înceapă.", style = MaterialTheme.typography.bodyMedium)
        }
        kid.devices.mapNotNull(KidTexts::deviceProblem).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = VatraColors.Danger)
        }
    }
}

@Composable
private fun TierAdviceCard(advice: TierAdviceOut, busy: Boolean, onAnswer: (Boolean) -> Unit) {
    ColorCard(VatraColors.CalmContainer) {
        Text("Propunere: ${KidTexts.tierTitle(advice.toTier)}", style = MaterialTheme.typography.titleLarge)
        Text(advice.reason, style = MaterialTheme.typography.bodyLarge)
        Text(KidTexts.tierDetail(advice.toTier), style = MaterialTheme.typography.bodyMedium)
        BigButton("Da", enabled = !busy, color = VatraColors.Calm, onClick = { onAnswer(true) })
        SecondaryButton("Nu acum", enabled = !busy, onClick = { onAnswer(false) })
    }
}
