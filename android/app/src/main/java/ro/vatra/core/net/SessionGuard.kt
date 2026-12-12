package ro.vatra.core.net

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import ro.vatra.BuildConfig
import ro.vatra.app.VatraApp
import ro.vatra.core.Session
import ro.vatra.shield.onSessionLost

/**
 * Paznicul sesiunii: dacă serverul nu mai recunoaște telefonul (401 la o cerere făcută cu tokenul de acum),
 * telefonul curăță tot ce era al omului ([onSessionLost]), iar aplicația deschisă observă că tokenul a dispărut
 * și duce la „Intră din nou” (vezi MainActivity).
 *
 * Nu se pune pe cereri fără token, pe intrarea cu cont (`/account/login`, `/account/recover`: acolo 401 înseamnă
 * altceva), pe cererile făcute cu un token schimbat între timp, nici pe erori de rețea (acelea nu au răspuns).
 * Un singur 401 de felul acesta e de ajuns. După curățare tokenul lipsește, deci un al doilea 401 nu mai face
 * nimic: nu se poate ajunge la bucle. Pe televizor, calea e a lui (TvViewModel).
 */
internal object SessionGuard : Interceptor {

    private const val TAG = "VatraSession"
    private const val AUTHORIZATION = "Authorization"
    private const val BEARER = "Bearer "
    private const val UNAUTHORIZED = 401
    private val ENTRY_PATHS = listOf("/account/login", "/account/recover")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val lostState = MutableStateFlow(false)

    @Volatile
    private var leaving = false

    /** true după ce serverul a scos telefonul din cont; ecranul de intrare îl arată, apoi [clearNotice] îl șterge. */
    val lostNotice: StateFlow<Boolean> = lostState.asStateFlow()

    fun clearNotice() {
        lostState.value = false
    }

    /** Cât omul iese singur din cont, un 401 întârziat nu e „telefon scos din familie”. */
    suspend fun <T> whileLeaving(block: suspend () -> T): T {
        leaving = true
        try {
            return block()
        } finally {
            leaving = false
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code == UNAUTHORIZED && !BuildConfig.TV && !isEntryCall(request)) {
            val sent = request.header(AUTHORIZATION)?.removePrefix(BEARER)?.trim()
            if (!sent.isNullOrEmpty()) onUnauthorized(sent)
        }
        return response
    }

    private fun isEntryCall(request: Request): Boolean {
        val path = request.url.encodedPath
        return ENTRY_PATHS.any { path.endsWith(it) }
    }

    private fun onUnauthorized(sent: String) {
        if (leaving) return
        scope.launch {
            lock.withLock {
                // Tokenul s-a schimbat (a intrat altcineva) sau a fost deja curățat: nu mai e treaba noastră.
                if (leaving || Session.token() != sent) return@withLock
                Log.w(TAG, "Serverul nu mai recunoaște telefonul (401); curăț sesiunea")
                lostState.value = true
                onSessionLost(VatraApp.instance)
            }
        }
    }
}
