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
import ro.vatra.core.model.CheckResponse
import ro.vatra.core.model.CheckSource
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk
import ro.vatra.core.model.Situation
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.core.queue.HelpQueue
import ro.vatra.sensors.share.ondevice.OnDeviceAnalyzer
import ro.vatra.sensors.share.ondevice.OnDeviceSetting
import ro.vatra.sensors.share.ondevice.RulesUnavailableException
import java.io.IOException

/** Ce a primit ShareActivity: text partajat sau o imagine (captură). */
sealed interface ShareInput {
    data class Text(val text: String) : ShareInput
    data class Image(val uri: Uri) : ShareInput
}

/** Rezultatul afișat; [origin] spune dacă a verificat serverul sau [OnDeviceAnalyzer]. */
data class CheckOutcome(
    val risk: Risk,
    val patterns: List<Pattern>,
    val headline: String,
    val detail: String,
    val origin: CheckOrigin,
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

    /** Un link YouTube partajat de un tutore; [askFirst]: linkul pleacă la server doar după o apăsare. */
    data class ForKids(val link: String, val kids: List<KidOut>, val askFirst: Boolean) : ShareUiState

    /** [forKids]: mesajul conține și un link YouTube, iar omul e tutore; aprobarea vine după verificare. */
    data class Done(
        val outcome: CheckOutcome,
        val helperName: String?,
        val help: HelpState,
        val forKids: ForKids? = null,
    ) : ShareUiState
}

/**
 * Verificarea unui mesaj partajat (F2): OCR pe telefon pentru imagini, apoi
 * - cu „Verific mesajele doar pe telefon” pornită: doar [OnDeviceAnalyzer], fără nicio cerere la server;
 * - altfel `POST /companion/check`, iar fără server tot [OnDeviceAnalyzer], ca rezervă.
 * Ține starea peste rotirea ecranului. Nu loghează textul. Textul stă doar în memorie, cât e deschis ecranul.
 */
class ShareViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Working)
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    private var started = false
    private var helpJob: Job? = null
    private var shared: ShareInput? = null

    /** Verificarea deja făcută, cât e deschis „Aprobă pentru …”. */
    private var checked: ShareUiState.Done? = null

    /** Textul verificat, doar pentru request_id-ul de la „Cere părerea” (nu pleacă nicăieri). */
    private var checkedText: String? = null

    fun start(input: ShareInput?) {
        if (started) return
        started = true
        shared = input
        viewModelScope.launch {
            // Doar un link singur merge direct la aprobare; un mesaj cu link în el se verifică întâi, ca oricare altul.
            val onlyLink = input is ShareInput.Text && isOnlyYouTubeLink(input.text)
            val forKids = if (onlyLink) approvalFor(getApplication(), input) else null
            if (forKids != null) _state.value = forKids else check(input)
        }
    }

    /** „Verifică mesajul” de pe ecranul „Aprobă pentru …”: aceeași verificare ca pentru orice mesaj. */
    fun checkMessage() {
        if (_state.value !is ShareUiState.ForKids) return
        checked?.let { done ->
            _state.value = done
            return
        }
        _state.value = ShareUiState.Working
        viewModelScope.launch { check(shared) }
    }

    /** „Aprobă pentru …” de pe ecranul cu rezultatul verificării. */
    fun showApproval() {
        val done = _state.value as? ShareUiState.Done ?: return
        val forKids = done.forKids ?: return
        checked = done
        _state.value = forKids
    }

    private suspend fun check(input: ShareInput?) {
        val result = run(input)
        _state.value = result
        if (result !is ShareUiState.Done) return
        CheckEvents.onCheckShown(getApplication(), result.outcome.risk, result.outcome.origin)
        val forKids = approvalFor(getApplication(), input) ?: return
        _state.update { current -> if (current is ShareUiState.Done) current.copy(forKids = forKids) else current }
    }

    /**
     * „Cere părerea lui …”: HELP_REQUEST cu ASKED_FOR_OPINION, prin coada locală (merge și fără rețea).
     * Pleacă doar semnalul, fără text. request_id-ul se alege abia acum (vezi [ShareRequestIds]): același
     * mesaj, cerut din nou în 10 minute, dă același id, deci un singur incident; „Sar peste” nu lasă nimic.
     */
    fun askOpinion() {
        val done = _state.value as? ShareUiState.Done ?: return
        val text = checkedText ?: return
        if (done.help is HelpState.Queued || helpJob?.isActive == true) return
        helpJob = viewModelScope.launch {
            try {
                val requestId = HelpQueue.enqueue(
                    getApplication(),
                    HelpKind.HELP_REQUEST,
                    Situation.ASKED_FOR_OPINION,
                    requestId = ShareRequestIds.forMessage(Session.member()?.id.orEmpty(), text),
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
        checked = checked?.copy(help = help)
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
            if (OnDeviceSetting.enabled(getApplication())) {
                checkLocally(text, CheckOrigin.PHONE_ONLY, reason = "setarea doar pe telefon")
            } else {
                checkWithServer(text, source)
            }
        } catch (e: HttpException) {
            return ShareUiState.Failed(NetErrors.userMessage(e)) // 4xx: cererea e greșită, nu lipsește serverul
        } catch (e: RulesUnavailableException) {
            return ShareUiState.Failed(RULES_UNAVAILABLE)
        }
        checkedText = text
        return ShareUiState.Done(outcome, HelperActions.firstHelper()?.displayName, HelpState.Idle)
    }

    /** Serverul; fără el (timeout, rețea, 5xx, răspuns neînțeles) analizorul de pe telefon. 4xx aruncă. */
    private suspend fun checkWithServer(text: String, source: CheckSource): CheckOutcome = try {
        checkOnServer(text, source) ?: checkLocally(text, CheckOrigin.PHONE_FALLBACK, reason = "timeout")
    } catch (e: IOException) {
        checkLocally(text, CheckOrigin.PHONE_FALLBACK, reason = "fără rețea")
    } catch (e: HttpException) {
        if (e.code() < SERVER_ERROR) throw e
        checkLocally(text, CheckOrigin.PHONE_FALLBACK, reason = "server ${e.code()}")
    } catch (e: SerializationException) {
        checkLocally(text, CheckOrigin.PHONE_FALLBACK, reason = "răspuns neînțeles")
    }

    /** @return null dacă serverul nu a răspuns în [CHECK_TIMEOUT_MS]. */
    private suspend fun checkOnServer(text: String, source: CheckSource): CheckOutcome? {
        val response = withTimeoutOrNull(CHECK_TIMEOUT_MS) {
            Net.api().check(CheckRequest(text = text, source = source))
        } ?: return null
        return outcomeOf(response, CheckOrigin.SERVER)
    }

    /** @throws RulesUnavailableException dacă regulile din assets nu pot fi încărcate. */
    private suspend fun checkLocally(text: String, origin: CheckOrigin, reason: String): CheckOutcome {
        Log.i(TAG, "Verificare pe telefon ($reason)")
        return outcomeOf(OnDeviceAnalyzer.check(getApplication(), text), origin)
    }

    private fun outcomeOf(response: CheckResponse, origin: CheckOrigin) = CheckOutcome(
        risk = response.risk,
        patterns = response.patterns.filter { it != Pattern.NONE },
        headline = response.headline,
        detail = response.detail,
        origin = origin,
    )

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
        private const val RULES_UNAVAILABLE =
            "Nu am putut verifica mesajul pe telefon. Dacă ai o îndoială, sună pe cineva cunoscut."
    }
}
