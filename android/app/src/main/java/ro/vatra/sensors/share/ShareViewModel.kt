package ro.vatra.sensors.share

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.common.MlKitException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.CHECK_TEXT_MAX_LENGTH
import ro.vatra.core.model.CheckRequest
import ro.vatra.core.model.CheckSource
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk
import ro.vatra.core.model.Situation
import ro.vatra.core.model.isValidRequestId
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.core.queue.HelpQueue
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/** Ce a primit ShareActivity: text partajat sau o imagine (captură). */
sealed interface ShareInput {
    data class Text(val text: String) : ShareInput
    data class Image(val uri: Uri) : ShareInput
}

/** Rezultatul afișat. [offline] = verificat doar pe telefon, cu [LocalRules]. */
data class CheckOutcome(
    val risk: Risk,
    val patterns: List<Pattern>,
    val headline: String,
    val detail: String,
    val offline: Boolean,
    /** Același mesaj (același check_id) dă același request_id, deci un singur incident. */
    val requestId: String,
)

/** Starea butonului „Cere părerea”. */
sealed interface HelpState {
    data object Idle : HelpState
    data class Queued(val status: DeliveryStatus) : HelpState
    data class Failed(val message: String) : HelpState
}

sealed interface ShareUiState {
    data object Working : ShareUiState
    data object NoSession : ShareUiState
    data class Failed(val message: String) : ShareUiState
    data class Done(val outcome: CheckOutcome, val helperName: String?, val help: HelpState) : ShareUiState
}

/**
 * Verificarea unui mesaj partajat (F2): OCR pe telefon pentru imagini, `POST /companion/check`,
 * iar fără server regulile locale. Ține starea peste rotirea ecranului. Nu loghează textul.
 */
class ShareViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Working)
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    private var started = false
    private var helpJob: Job? = null

    fun start(input: ShareInput?) {
        if (started) return
        started = true
        viewModelScope.launch { _state.value = run(input) }
    }

    /** „Cere părerea lui …”: HELP_REQUEST cu ASKED_FOR_OPINION, prin coada locală (merge și fără rețea). */
    fun askOpinion() {
        val done = _state.value as? ShareUiState.Done ?: return
        if (done.help is HelpState.Queued || helpJob?.isActive == true) return
        helpJob = viewModelScope.launch {
            try {
                val requestId = HelpQueue.enqueue(
                    getApplication(),
                    HelpKind.HELP_REQUEST,
                    Situation.ASKED_FOR_OPINION,
                    requestId = done.outcome.requestId,
                )
                setHelp(HelpState.Queued(DeliveryStatus.PENDING))
                VatraDb.get(getApplication()).outbox().observe(requestId).filterNotNull().collect { item ->
                    setHelp(HelpState.Queued(item.status))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cererea de părere nu a putut fi pusă în coadă (${e.javaClass.simpleName})")
                setHelp(HelpState.Failed(NetErrors.userMessage(e)))
            }
        }
    }

    private fun setHelp(help: HelpState) {
        _state.update { current -> if (current is ShareUiState.Done) current.copy(help = help) else current }
    }

    private suspend fun run(input: ShareInput?): ShareUiState {
        if (Session.token() == null) return ShareUiState.NoSession
        if (input == null) return ShareUiState.Failed("Nu am primit niciun mesaj de verificat.")
        val raw = when (input) {
            is ShareInput.Text -> input.text
            is ShareInput.Image -> readImage(input.uri) ?: return ShareUiState.Failed(IMAGE_UNREADABLE)
        }
        val text = raw.trim().take(CHECK_TEXT_MAX_LENGTH)
        if (text.isEmpty()) {
            val message = if (input is ShareInput.Image) IMAGE_WITHOUT_TEXT else "Mesajul primit este gol."
            return ShareUiState.Failed(message)
        }
        val source = if (input is ShareInput.Image) CheckSource.SHARE_IMAGE else CheckSource.SHARE_TEXT
        val outcome = try {
            checkOnServer(text, source) ?: checkLocally(text, reason = "timeout")
        } catch (e: IOException) {
            checkLocally(text, reason = "fără rețea")
        } catch (e: HttpException) {
            if (e.code() < SERVER_ERROR) return ShareUiState.Failed(NetErrors.userMessage(e))
            checkLocally(text, reason = "server ${e.code()}")
        } catch (e: SerializationException) {
            checkLocally(text, reason = "răspuns neînțeles")
        }
        return ShareUiState.Done(outcome, HelperActions.firstHelper()?.displayName, HelpState.Idle)
    }

    /** @return null dacă serverul nu a răspuns în [CHECK_TIMEOUT_MS]. */
    private suspend fun checkOnServer(text: String, source: CheckSource): CheckOutcome? {
        val response = withTimeoutOrNull(CHECK_TIMEOUT_MS) {
            Net.api().check(CheckRequest(text = text, source = source))
        } ?: return null
        return CheckOutcome(
            risk = response.risk,
            patterns = response.patterns.filter { it != Pattern.NONE },
            headline = response.headline,
            detail = response.detail,
            offline = false,
            requestId = requestIdFor(response.checkId),
        )
    }

    private suspend fun checkLocally(text: String, reason: String): CheckOutcome {
        Log.i(TAG, "Verificare locală ($reason)")
        val verdict = LocalRules.check(text)
        return CheckOutcome(
            risk = verdict.risk,
            patterns = verdict.patterns,
            headline = verdict.headline,
            detail = verdict.detail,
            offline = true,
            requestId = offlineRequestIdFor(Session.member()?.id.orEmpty(), text),
        )
    }

    private suspend fun readImage(uri: Uri): String? = try {
        Ocr.extractText(getApplication(), uri)
    } catch (e: IOException) {
        Log.w(TAG, "Imaginea partajată nu poate fi citită (${e.javaClass.simpleName})")
        null
    } catch (e: MlKitException) {
        Log.w(TAG, "Recunoașterea textului a eșuat (cod ${e.errorCode})")
        null
    } catch (e: SecurityException) {
        Log.w(TAG, "Nu am acces la imaginea partajată")
        null
    }

    companion object {
        private const val TAG = "VatraShare"
        private const val CHECK_TIMEOUT_MS = 10_000L
        private const val SERVER_ERROR = 500
        private const val IMAGE_UNREADABLE =
            "Nu am putut citi imaginea. Încearcă să partajezi mesajul ca text."
        private const val IMAGE_WITHOUT_TEXT =
            "Nu am găsit text în imagine. Încearcă să partajezi mesajul ca text."

        /** „chk_abc” → „req_abc”; dacă nu iese un request_id valid, unul nou, la întâmplare. */
        fun requestIdFor(checkId: String): String =
            ("req_" + checkId.removePrefix("chk_")).takeIf(::isValidRequestId) ?: randomRequestId()

        /**
         * Fără server nu avem check_id: id-ul vine din același mesaj (spațiile normalizate) și
         * același om, ca două partajări fără rețea să dea tot o singură cerere. Diferă de id-ul
         * de pe server, deci o partajare fără rețea și una cu rețea dau două cereri.
         */
        fun offlineRequestIdFor(memberId: String, text: String): String {
            val normalized = text.trim().replace(SPACES, " ")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$memberId\u0000$normalized".toByteArray(Charsets.UTF_8))
            return "req_off_" + digest.take(OFFLINE_ID_BYTES).joinToString("") { "%02x".format(it) }
        }

        private val SPACES = Regex("\\s+")
        private const val OFFLINE_ID_BYTES = 12

        private fun randomRequestId(): String = "req_" + UUID.randomUUID().toString().replace("-", "")
    }
}
