package ro.vatra.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.net.KidsApi
import ro.vatra.core.net.Net
import ro.vatra.core.push.InboxEvents
import ro.vatra.ui.plans.serverDetail
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/*
 * „Copiii mei”: apelurile la server și bucățile de stare folosite de toate ecranele tutorelui.
 * În log ajung doar ce s-a cerut și codul HTTP: niciodată titluri, căutări, domenii sau coduri.
 */

private const val TAG = "VatraKids"

/** Cât de des se reîmprospătează „Copiii mei” cât ecranul e vizibil. */
const val KIDS_POLL_MS = 10_000L

/** Codurile la care serverul zonei copilului scrie un mesaj pentru om. */
private val READABLE_CODES = setOf(403, 404, 409, 410, 422, 429, 503)

/** Știe serverul de zona copilului? null = încă nu am întrebat. Un server mai vechi răspunde 404 sau 501. */
object KidsAvailability {
    private val ROUTE_MISSING = setOf(404, 501)
    private val state = MutableStateFlow<Boolean?>(null)
    val available: StateFlow<Boolean?> = state.asStateFlow()

    internal fun onResult(result: UiResult<*>) {
        when {
            result is UiResult.Ok -> state.value = true
            result is UiResult.Error && result.httpCode in ROUTE_MISSING -> state.value = false
        }
    }
}

/** Are copilul ceva de văzut: cerere, alertă, acțiuni nevăzute, propunere de treaptă sau dispozitiv cu probleme? */
fun KidOut.needsAttention(): Boolean =
    openRequests > 0 || unseenAlerts > 0 || unseenActions > 0 || tierAdvice != null ||
        devices.any { KidTexts.deviceProblem(it) != null }

/**
 * Copilul pe care „Copiii mei” îl deschide direct, din notificare: singurul care are ceva de văzut sau, dacă nu are
 * niciunul, singurul copil din listă. null = rămâne lista, și când așteaptă o propunere de tutore (ea se vede acolo).
 */
fun KidsResponse.singleToOpen(): KidOut? {
    if (offers.isNotEmpty()) return null
    val waiting = kids.filter(KidOut::needsAttention)
    return when {
        waiting.size == 1 -> waiting.single()
        waiting.isEmpty() && kids.size == 1 -> kids.single()
        else -> null
    }
}

suspend fun loadKids(): UiResult<KidsResponse> =
    kidCall("copiii mei") { kids() }.also(KidsAvailability::onResult)

/** Ca `planCall`: un apel la zona copilului, cu mesajul în română scris de server, dacă există. */
suspend fun <T> kidCall(what: String, block: suspend KidsApi.() -> T): UiResult<T> {
    var detail: String? = null
    val result = uiCall(TAG, what) {
        try {
            Net.kids().block()
        } catch (e: HttpException) {
            detail = serverDetail(e, READABLE_CODES)
            throw e
        }
    }
    val message = detail
    return if (result is UiResult.Error && message != null) result.copy(message = message) else result
}

/** Reîmprospătare cât ecranul e vizibil: imediat, la [intervalMs] și când vine o notificare. */
@Composable
fun KidsRefresh(key: Any?, enabled: Boolean = true, intervalMs: Long = KIDS_POLL_MS, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentBlock by rememberUpdatedState(block)
    PollWhileVisible(key = key, enabled = enabled, intervalMs = intervalMs) { currentBlock() }
    LaunchedEffect(enabled, lifecycle) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            InboxEvents.refresh.collect { currentBlock() }
        }
    }
}

/** O acțiune o dată, cu mesajul de reușită sau de eroare; după fiecare, ecranul se recitește. */
@Stable
class KidActions(private val scope: CoroutineScope, private val reload: suspend () -> Unit) {
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun <T> run(success: String?, action: suspend () -> UiResult<T>, onOk: (T) -> Unit = {}) {
        if (busy) return
        busy = true
        notice = null
        error = null
        scope.launch {
            try {
                when (val result = action()) {
                    is UiResult.Ok -> {
                        notice = success
                        onOk(result.value)
                    }
                    is UiResult.Error -> error = result.message
                }
                reload()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberKidActions(reload: suspend () -> Unit = {}): KidActions {
    val scope = rememberCoroutineScope()
    val currentReload by rememberUpdatedState(reload)
    return remember { KidActions(scope) { currentReload() } }
}

@Composable
fun ActionMessages(actions: KidActions) {
    actions.notice?.let { MessageBox(it, MessageKind.SUCCESS) }
    actions.error?.let { MessageBox(it, MessageKind.ERROR) }
}
