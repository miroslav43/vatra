package ro.vatra.core.connection

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.VatraDb
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Contoarele săptămânale pentru rezumatul ALL_GOOD (coloana „Țintă”), doar pe telefon, ca
 * ShieldStats: mesaje verificate (F2, și cele verificate doar pe telefon), avertizări arătate
 * (F1 și F2), cereri de ajutor trimise. Fără conținut și fără ore exacte: doar ziua de început a
 * perioadei și trei numere, într-o singură cheie ShieldMeta (`aaaa-ll-zz|verificate|avertizări|cereri`).
 *
 * AllGoodWorker le trimite o dată pe săptămână (doar dacă există un acord ALL_GOOD) și apoi le
 * scade cu cât a trimis. Toate scrierile sunt în procesul aplicației, deci un Mutex ajunge.
 */
object WeeklyCounters {
    private const val TAG = "VatraWeekly"
    private const val KEY = "family_weekly_counts"
    private const val SEPARATOR = '|'
    private const val FIELDS = 4
    const val MAX_COUNT = 10_000
    private const val MIN_PERIOD_DAYS = 1
    private const val MAX_PERIOD_DAYS = 31

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    enum class Counter { MESSAGES_CHECKED, WARNINGS, HELP_REQUESTS }

    data class Snapshot(val since: LocalDate, val messagesChecked: Int, val warnings: Int, val helpRequests: Int) {
        /** Zilele perioadei, între 1 și 31 (limitele contractului). */
        fun periodDays(today: LocalDate = LocalDate.now()): Int =
            ChronoUnit.DAYS.between(since, today).toInt().coerceIn(MIN_PERIOD_DAYS, MAX_PERIOD_DAYS)

        fun plus(counter: Counter): Snapshot = when (counter) {
            Counter.MESSAGES_CHECKED -> copy(messagesChecked = (messagesChecked + 1).coerceAtMost(MAX_COUNT))
            Counter.WARNINGS -> copy(warnings = (warnings + 1).coerceAtMost(MAX_COUNT))
            Counter.HELP_REQUESTS -> copy(helpRequests = (helpRequests + 1).coerceAtMost(MAX_COUNT))
        }

        /** Ce rămâne după trimitere: ce s-a adunat între timp, cu perioada nouă începând azi. */
        fun minus(sent: Snapshot, today: LocalDate): Snapshot = Snapshot(
            since = today,
            messagesChecked = (messagesChecked - sent.messagesChecked).coerceAtLeast(0),
            warnings = (warnings - sent.warnings).coerceAtLeast(0),
            helpRequests = (helpRequests - sent.helpRequests).coerceAtLeast(0),
        )

        fun encode(): String = listOf(since, messagesChecked, warnings, helpRequests).joinToString(SEPARATOR.toString())
    }

    /** +1, fără să întârzie apelantul; o eroare de bază de date doar se loghează (fără date). */
    fun record(context: Context, counter: Counter) {
        val app = context.applicationContext
        scope.launch {
            try {
                update(app) { current -> current.plus(counter) }
            } catch (e: Exception) {
                Log.w(TAG, "Contorul nu s-a putut salva (${e.javaClass.simpleName})")
            }
        }
    }

    suspend fun snapshot(context: Context): Snapshot {
        val dao = VatraDb.get(context).shieldMeta()
        return mutex.withLock { decode(dao.get(KEY)) ?: fresh() }
    }

    /** După un rezumat trimis (sau fără acord): perioada nouă pornește azi, fără ce s-a trimis. */
    suspend fun clear(context: Context, sent: Snapshot) {
        update(context) { current -> current.minus(sent, LocalDate.now()) }
    }

    private suspend fun update(context: Context, change: (Snapshot) -> Snapshot) {
        val dao = VatraDb.get(context).shieldMeta()
        mutex.withLock {
            val next = change(decode(dao.get(KEY)) ?: fresh())
            dao.put(ShieldMeta(KEY, next.encode()))
        }
    }

    private fun fresh(): Snapshot = Snapshot(LocalDate.now(), 0, 0, 0)

    private fun decode(raw: String?): Snapshot? {
        val parts = raw?.split(SEPARATOR) ?: return null
        if (parts.size != FIELDS) return null
        val since = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return null
        val numbers = parts.drop(1).map { it.toIntOrNull()?.takeIf { value -> value in 0..MAX_COUNT } ?: return null }
        return Snapshot(since, numbers[0], numbers[1], numbers[2])
    }
}
