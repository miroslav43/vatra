package ro.vatra.core.net

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import okhttp3.Interceptor
import okhttp3.Response
import ro.vatra.BuildConfig
import ro.vatra.app.VatraApp
import java.time.Instant

/**
 * Ora serverului Vatra, dusă mai departe cu [SystemClock.elapsedRealtime]. Limita de minute și „Pauză pentru
 * adulți” nu se iau după ceasul televizorului: un copil îl poate muta din Setări.
 *
 * Ultima oră primită rămâne pe disc. În aceeași pornire a aparatului e la fel de bună; după o repornire fără
 * internet, ceasul merge de la ea înainte, deci poate rămâne în urmă, dar nu sare la o zi nouă.
 */
object TrustedClock : Interceptor {

    private const val PREFS = "vatra_clock"
    private const val KEY_SERVER = "server_ms"
    private const val KEY_ELAPSED = "elapsed_ms"
    private const val KEY_BOOT = "boot"
    private const val SAVE_EVERY_MS = 60_000L

    private val host = BuildConfig.BASE_URL.substringAfter("://").substringBefore('/').substringBefore(':')
    private val prefs by lazy { VatraApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val boot by lazy { Settings.Global.getInt(VatraApp.instance.contentResolver, Settings.Global.BOOT_COUNT, -1) }

    /** Ora de la care pornește ceasul aparatului. [exact]: confirmată de server în pornirea aceasta. */
    private class Anchor(val offsetMs: Long, val exact: Boolean)

    private val saved: Anchor? by lazy {
        val server = prefs.getLong(KEY_SERVER, 0)
        val elapsed = prefs.getLong(KEY_ELAPSED, 0)
        val sameBoot = boot >= 0 && prefs.getInt(KEY_BOOT, -1) == boot && elapsed <= SystemClock.elapsedRealtime()
        when {
            server == 0L -> null
            sameBoot -> Anchor(server - elapsed, exact = true)
            else -> Anchor(server, exact = false)
        }
    }

    @Volatile
    private var fresh: Anchor? = null

    @Volatile
    private var savedAt = 0L

    /** Ora e cea a serverului, nu o estimare de după o repornire fără internet. */
    val isExact: Boolean get() = (fresh ?: saved)?.exact == true

    /** Ceasul aparatului e folosit doar cât nu am vorbit niciodată cu serverul, deci fără nicio politică. */
    fun nowMs(): Long =
        (fresh ?: saved)?.let { it.offsetMs + SystemClock.elapsedRealtime() } ?: System.currentTimeMillis()

    fun now(): Instant = Instant.ofEpochMilli(nowMs())

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.request.url.host == host) response.headers.getDate("Date")?.let { anchor(it.time) }
        return response
    }

    private fun anchor(serverMs: Long) {
        val elapsed = SystemClock.elapsedRealtime()
        fresh = Anchor(serverMs - elapsed, exact = true)
        if (savedAt != 0L && elapsed - savedAt < SAVE_EVERY_MS) return
        savedAt = elapsed
        prefs.edit {
            putLong(KEY_SERVER, serverMs)
            putLong(KEY_ELAPSED, elapsed)
            putInt(KEY_BOOT, boot)
        }
    }
}
