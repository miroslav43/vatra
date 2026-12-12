package ro.vatra.ui.connection

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.SuggestionActionResponse
import ro.vatra.core.model.SuggestionOut
import ro.vatra.core.net.Net
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.openDialer
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraSuggestion"

/**
 * Sugestia agentului Legătură (`GET /me/suggestion`), pe ecranul principal al fiecărui rol:
 * „N-ați mai vorbit de ceva vreme. Vrei să-l suni pe Andrei?”.
 *
 * - „Sună-l acum”: formarea numărului salvat pe telefon (ACTION_DIAL; dacă lipsește, îl cere),
 *   apoi `done` („Am sunat”), care înregistrează contactul;
 * - „Anunță-l că vrei să vorbiți”: `notify` (o propunere PROPOSAL prin poartă);
 * - „Sar peste”: `dismiss`, fără nicio urmare; nu mai întrebăm câteva zile.
 *
 * Principiul 5: o vede doar omul de pe acest telefon. Fără notificare. Se recitește la revenirea
 * pe ecran; fără rețea, cardul pur și simplu nu apare.
 */
@Composable
fun ConnectionSuggestion() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var suggestion by remember { mutableStateOf<SuggestionOut?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askPhone by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            when (val result = uiCall(TAG, "sugestia") { Net.api().suggestion() }) {
                is UiResult.Ok -> suggestion = result.value.suggestion
                is UiResult.Error -> Unit  // fără rețea: nu arătăm nimic
            }
        }
        onPauseOrDispose { job.cancel() }
    }

    notice?.let { MessageBox(it, MessageKind.SUCCESS) }
    val current = suggestion ?: return
    val act: (suspend () -> SuggestionActionResponse, String?) -> Unit = { call, done ->
        runAction(scope, call, onBusy = { busy = it }) { failure ->
            if (failure == null) {
                suggestion = null
                notice = done
                error = null
            } else {
                error = failure
            }
        }
    }
    val dialAndMarkDone: (String) -> Unit = { phone ->
        if (openDialer(context, phone)) {
            act({ Net.api().suggestionDone(current.suggestionId) }, null)
        } else {
            error = NO_DIALER_MESSAGE
        }
    }

    InfoCard {
        Text(suggestionText(current.candidateName), style = MaterialTheme.typography.titleLarge)
        error?.let { MessageBox(it, MessageKind.ERROR) }
        BigButton(text = RomanianNames.callNow(current.candidateName), color = VatraColors.Calm, enabled = !busy, onClick = {
            scope.launch {
                val phone = Session.phone(current.candidateId)
                if (phone != null) dialAndMarkDone(phone) else askPhone = true
            }
        })
        SecondaryButton(text = RomanianNames.letKnowYouWantToTalk(current.candidateName), enabled = !busy, onClick = {
            act({ Net.api().suggestionNotify(current.suggestionId) }, RomanianNames.notifiedWantToTalk(current.candidateName))
        })
        SmallLink("Sar peste", onClick = {
            if (!busy) act({ Net.api().suggestionDismiss(current.suggestionId) }, null)
        })
    }
    if (askPhone) {
        PhoneDialog(
            personName = current.candidateName,
            memberId = current.candidateId,
            onDismiss = { askPhone = false },
            onSaved = { phone ->
                askPhone = false
                dialAndMarkDone(phone)
            },
        )
    }
}

/** Una dintre cele trei acțiuni; [onResult] primește null la reușită, altfel mesajul pentru om. */
private fun runAction(
    scope: CoroutineScope,
    call: suspend () -> SuggestionActionResponse,
    onBusy: (Boolean) -> Unit,
    onResult: (String?) -> Unit,
) {
    scope.launch {
        onBusy(true)
        when (val result = uiCall(TAG, "răspunsul la sugestie") { call() }) {
            is UiResult.Ok -> onResult(null)
            is UiResult.Error -> onResult(result.message)
        }
        onBusy(false)
    }
}
