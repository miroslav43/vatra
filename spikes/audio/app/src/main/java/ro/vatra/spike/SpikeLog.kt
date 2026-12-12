package ro.vatra.spike

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jurnalul spike-ului: tot ce apare în UI apare și în logcat cu tag-ul [TAG].
 * Evenimentele (text, fără sunet și fără numere complete) se păstrează în SharedPreferences,
 * ca să rămână vizibile și dacă procesul a fost repornit între apel și deschiderea aplicației.
 */
object SpikeLog {
    const val TAG = "VatraSpike"

    private const val MAX_EVENTS = 80
    private const val PREFS_NAME = "spike_events"
    private const val PREFS_KEY = "events"

    @Volatile
    private var events: List<String> = emptyList()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        events = p.getString(PREFS_KEY, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()
    }

    /** Eveniment: în logcat și în lista din UI. */
    fun event(message: String) {
        val clean = message.replace('\n', ' ')
        Log.i(TAG, clean)
        val line = "${timestamp()}  $clean"
        synchronized(this) {
            events = (listOf(line) + events).take(MAX_EVENTS)
            prefs?.edit()?.putString(PREFS_KEY, events.joinToString("\n"))?.apply()
        }
    }

    /** Doar logcat (de exemplu nivelul pe secundă, ca să nu umple lista din UI). */
    fun info(message: String) {
        Log.i(TAG, message)
    }

    fun error(message: String, throwable: Throwable? = null) {
        Log.e(TAG, message, throwable)
        val detail = throwable?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
        event("EROARE: $message$detail")
    }

    fun recentEvents(): List<String> = events

    fun clear() {
        synchronized(this) {
            events = emptyList()
            prefs?.edit()?.remove(PREFS_KEY)?.apply()
        }
        Log.i(TAG, "evenimente șterse din UI")
    }

    fun timestamp(): String = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
}
