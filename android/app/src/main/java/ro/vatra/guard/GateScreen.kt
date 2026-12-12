package ro.vatra.guard

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.model.KidRequestCreate
import ro.vatra.core.model.KidRequestState
import ro.vatra.core.model.PhonePolicy
import ro.vatra.core.model.TargetKind
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraGuard"
private const val CHECK_MS = 5_000L

/** BLOCKED: se poate cere voie. WAITING: întrebarea e la un părinte. ALLOWED: aplicația e din nou deschisă. */
internal enum class GatePhase { BLOCKED, SENDING, WAITING, ALLOWED }

/**
 * „Cer voie” pentru o aplicație oprită. Hotărăsc mereu regulile de pe telefon ([PhoneZone]), aceleași pe care le
 * urmează [AppGate]: altfel „Deschide” ar duce la un joc care se oprește din nou. Trăiește cât ecranul.
 */
internal class GateAsk(private val packageName: String) {
    var phase by mutableStateOf(GatePhase.BLOCKED)
        private set
    var note by mutableStateOf<String?>(null)
        private set

    fun onRules(policy: PhonePolicy?) {
        val blocked = policy != null && policy.blocked.any { it.packageName == packageName }
        val asked = policy != null && packageName in policy.pending
        when {
            !blocked -> show(GatePhase.ALLOWED)
            asked -> show(GatePhase.WAITING)
            // Cererea nu mai așteaptă, iar aplicația e tot oprită: a răspuns cineva „nu”.
            phase == GatePhase.WAITING -> show(GatePhase.BLOCKED, STAYS_OFF)
            phase == GatePhase.ALLOWED -> show(GatePhase.BLOCKED)
        }
    }

    suspend fun check(context: Context) {
        val result = PhoneZone.refresh(context)
        if (result is UiResult.Ok) onRules(result.value)
    }

    suspend fun ask(context: Context) {
        if (phase != GatePhase.BLOCKED) return
        show(GatePhase.SENDING)
        if (!PhoneZone.mayTalk(context)) {
            if (phase == GatePhase.SENDING) show(GatePhase.BLOCKED, READ_FIRST)
            return
        }
        val result = uiCall(TAG, "cererea") { Net.kids().ask(KidRequestCreate(TargetKind.APP, packageName)) }
        when (result) {
            is UiResult.Ok -> when (result.value.state) {
                KidRequestState.OPEN -> show(GatePhase.WAITING)
                KidRequestState.DENIED -> show(GatePhase.BLOCKED, result.value.answerText ?: STAYS_OFF)
                KidRequestState.APPROVED -> {
                    check(context)
                    if (phase == GatePhase.SENDING) show(GatePhase.WAITING) // fără reguli noi încă; le caută mai departe
                }
            }
            is UiResult.Error -> show(GatePhase.BLOCKED, result.message)
        }
    }

    private fun show(phase: GatePhase, note: String? = null) {
        this.phase = phase
        this.note = note
    }

    private companion object {
        const val READ_FIRST = "Deschide întâi Vatra și citește ce e nou. Apoi poți cere voie."
        const val STAYS_OFF = "Deocamdată nu se poate. Dacă vrei să știi de ce, vorbiți împreună."
    }
}

@Composable
internal fun GateScreen(app: GateApp, onHome: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ask = remember { GateAsk(app.packageName) }
    LaunchedEffect(ask) { PhoneZone.observe(context).collect { ask.onRules(it) } }
    // O dată la deschidere: poate cineva tocmai a dat voie, iar telefonul încă nu știe.
    LaunchedEffect(ask) { ask.check(context) }
    PollWhileVisible(key = ask, enabled = ask.phase == GatePhase.WAITING, intervalMs = CHECK_MS) { ask.check(context) }

    GateContent(
        app = app,
        phase = ask.phase,
        note = ask.note,
        onAsk = { scope.launch { ask.ask(context) } },
        onOpen = onOpen,
        onHome = onHome,
    )
}

@Composable
internal fun GateContent(
    app: GateApp,
    phase: GatePhase,
    note: String?,
    onAsk: () -> Unit,
    onOpen: () -> Unit,
    onHome: () -> Unit,
) {
    val allowed = phase == GatePhase.ALLOWED
    VatraScreen(title = null) {
        GateHeader(
            title = when {
                allowed -> "Ai primit voie"
                app.isGame -> "Jocul acesta e oprit"
                else -> "Aplicația aceasta e oprită"
            },
            name = app.title,
            icon = if (allowed) R.drawable.ic_check_circle_fill else R.drawable.ic_lock,
        )
        when (phase) {
            GatePhase.BLOCKED, GatePhase.SENDING -> Text(
                "Dacă vrei, poți cere voie. Întrebarea ajunge la un părinte.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            GatePhase.WAITING -> MessageBox(
                "Întrebarea a ajuns la părinte. Răspunsul apare aici. Poți să te întorci și mai târziu.",
                MessageKind.SUCCESS,
            )
            GatePhase.ALLOWED -> Unit
        }
        note?.let { MessageBox(it) }
        if (app.smallWindow && !allowed) MessageBox("Dacă a rămas o fereastră mică pe ecran, închide-o.")
        when (phase) {
            GatePhase.BLOCKED -> BigButton("Cer voie", onClick = onAsk)
            GatePhase.SENDING -> BigButton("Se trimite…", onClick = {}, enabled = false)
            GatePhase.WAITING -> Unit
            GatePhase.ALLOWED -> BigButton("Deschide", onClick = onOpen)
        }
        SecondaryButton("Acasă", onClick = onHome)
    }
}

@Composable
private fun GateHeader(title: String, name: String, icon: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(52.dp),
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
