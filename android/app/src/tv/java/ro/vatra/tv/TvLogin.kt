package ro.vatra.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.LoginKind
import ro.vatra.core.model.LoginRequest
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.UiResult

/**
 * „Intră cu contul copilului”: a doua cale pe ecranul cu cod. Numele și parola ajung doar la server, într-un singur
 * apel; aici nu se salvează și nu intră în log (accountCall scrie doar codul HTTP). Mesajele de eroare sunt ale
 * serverului, în română (nume sau parolă greșite, prea multe încercări, cont care nu e al unui copil).
 */
class TvLogin(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onReady: suspend (AcceptResponse) -> Unit,
) {

    /** Formularul e deschis: ecranul cu cod nu mai întreabă serverul. */
    var open by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set

    fun show() {
        problem = null
        open = true
    }

    /** „Înapoi la cod”. */
    fun hide() {
        if (busy) return
        problem = null
        open = false
    }

    fun reset() {
        busy = false
        problem = null
        open = false
    }

    fun submit(username: String, password: String) {
        if (busy) return
        val name = username.trim()
        if (name.isEmpty() || password.isEmpty()) {
            problem = "Scrie numele de utilizator și parola."
            return
        }
        busy = true
        problem = null
        scope.launch {
            val body = LoginRequest(name, password, LoginKind.TV, tvDeviceLabel(context))
            when (val result = accountCall("intrarea cu contul") { login(body) }) {
                is UiResult.Ok -> {
                    onReady(result.value)      // ecranul cu cod nu reapare: `phase` trece deja la CONNECTED
                    open = false
                }
                is UiResult.Error -> problem = result.message
            }
            busy = false
        }
    }
}
