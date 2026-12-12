package ro.vatra.shield

import android.content.Context
import android.database.SQLException
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.db.ShieldDomain
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.ClassifyRequest
import ro.vatra.core.model.ClassifyResponse
import ro.vatra.core.model.MINOR_BLOCKED_CATEGORIES
import ro.vatra.core.model.ShieldAction
import ro.vatra.core.model.VerdictSource
import ro.vatra.core.model.isValidDomain
import ro.vatra.core.net.Net
import java.io.IOException

/**
 * Clasificarea în fundal a domeniilor necunoscute, dar suspecte (`POST /shield/classify`, doar numele).
 *
 * Regula: domeniul e PERMIS cât timp se clasifică. Un verdict BLOCK cu `source` nenul (pe o categorie
 * blocată la minori) se salvează în Room, deci cererea următoare e blocată de VPN, după listă. WARN dă o
 * notificare blândă. `source: null` este rezerva serverului, nu un verdict: nu se salvează și se poate
 * reîncerca. ALLOW și WARN nu se salvează nicăieri: pe telefon nu rămâne o listă a site-urilor deschise.
 *
 * Limitele (ca un wildcard să nu poată umple harta și ca serverul să nu fie inundat):
 *  - harta încercărilor e LRU, cu cel mult [MAX_ENTRIES] intrări, iar intrările terminate expiră:
 *    un verdict după [DONE_TTL_MS], o eroare după [RETRY_AFTER_MS], o cerere agățată după [IN_FLIGHT_STALE_MS];
 *  - pe același domeniu înregistrabil (ultimele două etichete) se clasifică cel mult
 *    [MAX_NAMES_PER_REGISTRABLE] nume; de acolo înainte se clasifică domeniul înregistrabil însuși, iar un
 *    BLOCK pe el acoperă, prin potrivirea pe sufix, toate subdomeniile;
 *  - cel mult [MAX_IN_FLIGHT] cereri simultane și o găleată de [BUCKET_CAPACITY] jetoane, reumplută cu unul
 *    la [REFILL_MS]. Peste limită, domeniul rămâne permis și se încearcă la o interogare DNS ulterioară
 *    (TTL-ul scurt o aduce repede); în log apare o dată pe minut câte au fost amânate, fără domenii.
 *
 * Toată starea stă doar în memorie și dispare la oprirea scutului.
 */
internal class ShieldClassifier(private val context: Context, private val scope: CoroutineScope) {

    private enum class State { IN_FLIGHT, DONE, FAILED }

    private data class Attempt(val state: State, val at: Long, val registrable: String)

    private val lock = Any()
    private val attempts = object : LinkedHashMap<String, Attempt>(INITIAL_CAPACITY, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Attempt>?): Boolean = size > MAX_ENTRIES
    }
    private var inFlight = 0
    private var tokens = BUCKET_CAPACITY.toDouble()
    private var lastRefill = SystemClock.elapsedRealtime()
    private var deferred = 0
    private var lastLimitLog = 0L

    fun maybeClassify(domain: String) {
        if (!isValidDomain(domain)) return
        val target = synchronized(lock) { reserve(domain, SystemClock.elapsedRealtime()) } ?: return
        scope.launch { if (mayClassify(context)) classify(target) else finish(target, State.FAILED) }
    }

    /** Ce nume se clasifică acum (domeniul cerut sau domeniul lui înregistrabil), ori null. Sub [lock]. */
    private fun reserve(domain: String, now: Long): String? {
        val registrable = registrableOf(domain)
        val target = when {
            attempts.containsKey(domain) -> domain
            liveNamesUnder(registrable, now) < MAX_NAMES_PER_REGISTRABLE -> domain
            else -> registrable
        }
        if (!isValidDomain(target) || !isDue(attempts[target], now)) return null
        refill(now)
        if (inFlight >= MAX_IN_FLIGHT || tokens < 1.0) {
            noteDeferred(now)
            return null
        }
        tokens -= 1.0
        inFlight++
        attempts[target] = Attempt(State.IN_FLIGHT, now, registrable)
        return target
    }

    private fun isDue(previous: Attempt?, now: Long): Boolean {
        if (previous == null) return true
        val age = now - previous.at
        return when (previous.state) {
            State.IN_FLIGHT -> age >= IN_FLIGHT_STALE_MS
            State.FAILED -> age >= RETRY_AFTER_MS
            State.DONE -> age >= DONE_TTL_MS
        }
    }

    /** Câte nume din același domeniu înregistrabil sunt încă în hartă și neexpirate. */
    private fun liveNamesUnder(registrable: String, now: Long): Int =
        attempts.values.count { it.registrable == registrable && !isDue(it, now) }

    private fun refill(now: Long) {
        val elapsed = now - lastRefill
        if (elapsed <= 0) return
        tokens = minOf(BUCKET_CAPACITY.toDouble(), tokens + elapsed.toDouble() / REFILL_MS)
        lastRefill = now
    }

    private fun noteDeferred(now: Long) {
        deferred++
        if (now - lastLimitLog >= LIMIT_LOG_INTERVAL_MS) {
            Log.w(TAG, "Limita de clasificări atinsă: $deferred domenii amânate (rămân permise până la verdict)")
            deferred = 0
            lastLimitLog = now
        }
    }

    private fun finish(target: String, state: State) {
        synchronized(lock) {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            attempts[target] = Attempt(state, SystemClock.elapsedRealtime(), registrableOf(target))
        }
    }

    private suspend fun classify(target: String) {
        val started = SystemClock.elapsedRealtime()
        val verdict = try {
            Net.api().classify(ClassifyRequest(target))
        } catch (e: CancellationException) {
            synchronized(lock) { inFlight = (inFlight - 1).coerceAtLeast(0) }
            throw e
        } catch (e: IOException) {
            return failed(target, "rețea", e)
        } catch (e: HttpException) {
            return failed(target, "HTTP ${e.code()}", e)
        } catch (e: SerializationException) {
            return failed(target, "răspuns neașteptat", e)
        } catch (e: IllegalArgumentException) {
            return failed(target, "domeniu invalid", e)
        }
        val elapsed = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "Clasificare primită în $elapsed ms: ${verdict.action.wire}/${verdict.category.wire}")
        val source = verdict.source
        if (source == null) {
            // Rezerva serverului (pagina nu s-a putut citi sau modelul nu a răspuns): nu e un verdict.
            finish(target, State.FAILED)
            return
        }
        finish(target, State.DONE)
        apply(target, verdict, source)
    }

    private suspend fun apply(target: String, verdict: ClassifyResponse, source: VerdictSource) {
        if (!ShieldRules.normalize(verdict.domain).equals(target, ignoreCase = true)) {
            Log.w(TAG, "Verdictul primit e pentru alt domeniu; îl ignor")
            return
        }
        when (verdict.action) {
            ShieldAction.BLOCK -> if (verdict.category in MINOR_BLOCKED_CATEGORIES) {
                val entry = ShieldDomain(target, verdict.category, source, ShieldAction.BLOCK)
                ShieldRules.addDynamic(entry)
                try {
                    VatraDb.get(context).shieldDomains().upsertAll(listOf(entry))
                } catch (e: SQLException) {
                    // Regula rămâne în memorie pentru sesiunea asta; doar nu supraviețuiește repornirii.
                    Log.e(TAG, "Verdictul BLOCK nu s-a putut salva în Room", e)
                }
            }
            ShieldAction.WARN -> ShieldNotifications.showWarning(context)
            ShieldAction.ALLOW -> Unit
        }
    }

    private fun failed(target: String, reason: String, error: Throwable) {
        finish(target, State.FAILED)
        Log.w(TAG, "Clasificarea a eșuat ($reason): ${error.javaClass.simpleName}")
    }

    companion object {
        private const val TAG = "VatraShield"
        private const val MAX_ENTRIES = 512
        private const val INITIAL_CAPACITY = 64
        private const val LOAD_FACTOR = 0.75f
        private const val MAX_NAMES_PER_REGISTRABLE = 4
        private const val MAX_IN_FLIGHT = 4
        private const val BUCKET_CAPACITY = 10
        private const val REFILL_MS = 6_000.0                   // 10 cereri pe minut, în medie
        private const val DONE_TTL_MS = 30 * 60_000L
        private const val RETRY_AFTER_MS = 60_000L
        private const val IN_FLIGHT_STALE_MS = 60_000L
        private const val LIMIT_LOG_INTERVAL_MS = 60_000L

        /** eTLD+1 simplificat: ultimele două etichete (`a.b.casino.ro` → `casino.ro`). */
        fun registrableOf(domain: String): String = domain.split('.').takeLast(2).joinToString(".")
    }
}
