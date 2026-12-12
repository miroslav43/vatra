package ro.vatra.tv

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.PairPollRequest
import ro.vatra.core.model.PairStartRequest
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * Conectarea cu cod: cere un cod, îl arată și întreabă serverul până când părintele îl scrie în telefon.
 * Un cod expirat se înlocuiește singur. Codul și secretul nu ajung niciodată în log.
 */
class TvPairing(private val context: Context, private val onReady: suspend (AcceptResponse) -> Unit) {

    /** Codul de pe ecran; null cât îl cerem. */
    var code by mutableStateOf<String?>(null)
        private set

    /** Ce nu merge, pe înțeles; null când totul e bine. */
    var problem by mutableStateOf<String?>(null)
        private set

    private var secret: String? = null
    private var pollMs = DEFAULT_POLL_MS
    private var startedAt = 0L

    fun reset() {
        code = null
        secret = null
        problem = null
    }

    /** Un pas: cod nou sau o întrebare. Întoarce cât se așteaptă până la următorul. */
    suspend fun step(): Long {
        val current = secret
        val expired = SystemClock.elapsedRealtime() - startedAt > CODE_LIFE_MS
        return if (current == null || expired) requestCode() else poll(current)
    }

    private suspend fun requestCode(): Long {
        val body = PairStartRequest(KidDeviceKind.TV, tvDeviceLabel(context))
        return when (val result = uiCall(TAG, "codul de conectare") { Net.kids().pairStart(body) }) {
            is UiResult.Ok -> {
                secret = result.value.pollSecret
                code = result.value.code
                pollMs = result.value.pollSeconds.coerceIn(1, 30) * 1_000L
                startedAt = SystemClock.elapsedRealtime()
                problem = null
                pollMs
            }
            is UiResult.Error -> {
                reset()
                problem = if (result.httpCode == TOO_MANY) {
                    "Am cerut prea multe coduri. Încerc din nou peste un minut."
                } else {
                    "Nu pot ajunge la Vatra. Verifică internetul televizorului; încerc singur din nou."
                }
                if (result.httpCode == TOO_MANY) LONG_WAIT_MS else RETRY_MS
            }
        }
    }

    private suspend fun poll(current: String): Long {
        when (val result = uiCall(TAG, "conectarea") { Net.kids().pairPoll(PairPollRequest(current)) }) {
            is UiResult.Ok -> {
                problem = null
                result.value.session?.let { session ->
                    reset()
                    onReady(session)
                }
            }
            is UiResult.Error -> when (result.httpCode) {
                NOT_FOUND, GONE -> {
                    reset()          // expirat sau folosit: pasul următor cere altul
                    return 0L
                }
                else -> problem = "Nu pot ajunge la Vatra acum. Codul rămâne bun; încerc din nou."
            }
        }
        return pollMs
    }

    companion object {
        private const val TAG = "VatraTv"
        private const val DEFAULT_POLL_MS = 3_000L
        private const val RETRY_MS = 5_000L
        private const val LONG_WAIT_MS = 60_000L
        /** PAIR_TTL_MINUTES de pe server, măsurat fără ceasul televizorului (poate fi greșit). */
        private const val CODE_LIFE_MS = 10 * 60_000L
        private const val NOT_FOUND = 404
        private const val GONE = 410
        private const val TOO_MANY = 429
    }
}

private const val MAX_LABEL = 60

/** Numele pe care îl vede părintele în listă: cel dat televizorului în setări sau modelul. La cod și la cont. */
internal fun tvDeviceLabel(context: Context): String {
    val given = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
    val name = given?.takeIf { it.isNotBlank() } ?: "Televizor ${Build.MODEL}"
    return name.trim().take(MAX_LABEL)
}
