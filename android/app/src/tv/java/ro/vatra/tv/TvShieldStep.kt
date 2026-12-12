package ro.vatra.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.model.AdultPauseRequest
import ro.vatra.core.net.Net
import ro.vatra.shield.ShieldController
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * Întrebarea „Închidem YouTube-ul obișnuit?”. Vine înaintea informării copilului, cât părintele încă e lângă
 * televizor, iar „Nu acum” cere PIN-ul lui dacă există, ca să nu poată sări peste ea copilul.
 */
class TvShieldStep(
    private val vm: TvViewModel,
    private val scope: CoroutineScope,
    private val context: Context,
    private val store: TvStore,
) {

    /** Întrebarea e pe ecran. */
    var asking by mutableStateOf(false); private set

    /** „Nu acum” a cerut PIN-ul: ecranul de PIN ține locul întrebării. */
    var pinStep by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var note by mutableStateOf<String?>(null); private set

    private var tried = false

    /**
     * Cu acordul VPN dat, scutul pornește singur. Fără el întrebăm până primim un răspuns, și după o repornire:
     * informarea citită de copil nu ține loc de răspuns. După răspuns, întrebarea rămâne doar în „Setări”.
     */
    fun offer() {
        if (ShieldController.running.value) {
            asking = false
        } else if (ShieldController.prepareIntent(context) != null) {
            asking = !store.shieldAsked
        } else {
            asking = false
            if (tried) return
            tried = true
            ShieldController.start(context)
        }
    }

    /** Răspuns dat („Închide-l”, sau „Nu acum” cu PIN bun). Nu se mai întreabă singur. */
    fun close() {
        store.shieldAsked = true
        reset()
    }

    /** „Nu acum”, și Înapoi: cere PIN-ul dacă părintele a pus unul. */
    fun notNow() {
        if (vm.policy?.hasPin == true) {
            note = null
            pinStep = true
        } else {
            close()
        }
    }

    fun cancelPin() {
        if (busy) return
        note = null
        pinStep = false
    }

    fun onHidden() {
        tried = false
    }

    fun reset() {
        asking = false
        pinStep = false
        busy = false
        note = null
    }

    /** PIN-ul îl verifică serverul, cu aceleași limite de încercări ca la pauză. */
    fun skip(pin: String, onWrong: () -> Unit) {
        if (busy) return
        busy = true
        note = null
        scope.launch {
            when (val result = uiCall(TvViewModel.TAG, "PIN-ul") { Net.kids().checkPin(AdultPauseRequest(pin)) }) {
                is UiResult.Ok -> close()
                is UiResult.Error -> {
                    busy = false
                    if (!vm.handledDisconnect(result)) {
                        onWrong()
                        note = pinProblem(result)
                    }
                }
            }
        }
    }
}

/** Ce se spune la un PIN refuzat de server; la pauză și la întrebarea despre YouTube. */
internal fun pinProblem(error: UiResult.Error): String = when (error.httpCode) {
    403 -> "PIN-ul nu e bun. Mai încearcă."
    409 -> "Nu e pus încă un PIN. Părintele îl alege din Vatra, pe telefon."
    429 -> "Prea multe încercări. Așteaptă câteva minute."
    else -> error.message
}
