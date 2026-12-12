package ro.vatra.ui.helper

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.sync.Mutex
import ro.vatra.app.Routes
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.SignalType
import ro.vatra.core.net.Net
import ro.vatra.core.push.InboxEvents
import ro.vatra.ui.plans.PlansHomeCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraInbox"

/**
 * Cererile pentru omul de sprijin (`GET /inbox`): la intrare, apoi la 3 s cât ecranul e vizibil și
 * imediat la o notificare (InboxEvents). Cererile de ajutor au doar situația, urgența și ora; starea
 * scutului are doar activ/oprit. Fără transcrieri, numere sau sume (nici nu există în contract).
 */
@Composable
fun HelperInboxScreen(nav: NavController) {
    var items by remember { mutableStateOf<List<InboxItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val loading = remember { Mutex() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val reload: suspend () -> Unit = {
        if (loading.tryLock()) {
            try {
                when (val result = uiCall(TAG, "inbox") { Net.api().inbox() }) {
                    is UiResult.Ok -> {
                        items = result.value
                        error = null
                    }
                    is UiResult.Error -> error = result.message
                }
            } finally {
                loading.unlock()
            }
        }
    }

    PollWhileVisible(key = Unit) { reload() }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            InboxEvents.refresh.collect { reload() }
        }
    }

    VatraScreen(title = "Cereri de ajutor") {
        val current = items
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (current == null) {
            if (error == null) LoadingBlock()
        } else {
            InboxContent(current, onOpen = { incidentId -> nav.navigate(Routes.request(incidentId)) })
        }
        PlansHomeCard(nav)
        SmallLink("Familia mea", onClick = { nav.navigate(Routes.family) })
        SmallLink("Planurile noastre", onClick = { nav.navigate(Routes.plans) })
        SmallLink("Oamenii mei de sprijin", onClick = { nav.navigate(Routes.helpers) })
        SmallLink("Când pot fi anunțat", onClick = { nav.navigate(Routes.availability) })
        SmallLink("Jurnal", onClick = { nav.navigate(Routes.journal) })
        SmallLink("Ce se trimite despre mine", onClick = { nav.navigate(Routes.consents) })
    }
}

@Composable
private fun InboxContent(items: List<InboxItem>, onOpen: (String) -> Unit) {
    val requests = items.filter { it.kind != SignalType.SHIELD_STATUS }
    val shields = items.filter { it.kind == SignalType.SHIELD_STATUS }
    if (requests.isEmpty()) {
        Text(
            "Nicio cerere acum. Te anunțăm când cineva are nevoie de tine.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    requests.forEach { item -> HelpRequestCard(item, onOpen) }
    if (shields.isNotEmpty()) {
        Text("Protecții", style = MaterialTheme.typography.titleLarge)
        shields.forEach { item -> ShieldStatusCard(item) }
    }
}
