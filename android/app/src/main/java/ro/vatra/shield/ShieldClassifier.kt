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
import java.util.concurrent.ConcurrentHashMap

/**
 * Clasificarea în fundal a domeniilor necunoscute, dar suspecte (`POST /shield/classify`, doar numele).
 *
 * Regula: domeniul e PERMIS cât timp se clasifică. Un verdict BLOCK cu `source` nenul (pe o categorie
 * blocată la minori) se salvează în Room, deci cererea următoare e blocată de VPN, după listă. WARN dă o
 * notificare blândă. `source: null` este rezerva serverului, nu un verdict: nu se salvează și se poate
 * reîncerca. ALLOW și WARN nu se salvează nicăieri: pe telefon nu rămâne o listă a site-urilor deschise.
 *
 * O singură clasificare pe domeniu și pe sesiune a scutului; după o eroare de rețea se reîncearcă cel
 * devreme după [RETRY_AFTER_MS], la o cerere DNS nouă. Harta stă doar în memorie și dispare la oprire.
 */
internal class ShieldClassifier(private val context: Context, private val scope: CoroutineScope) {

    private data class Attempt(val failed: Boolean, val at: Long)

    private val attempts = ConcurrentHashMap<String, Attempt>()

    fun maybeClassify(domain: String) {
        if (!isValidDomain(domain)) return
        if (attempts.size >= MAX_DOMAINS_PER_SESSION && !attempts.containsKey(domain)) return
        val now = SystemClock.elapsedRealtime()
        var shouldStart = false
        attempts.compute(domain) { _, previous ->
            val retry = previous != null && previous.failed && now - previous.at >= RETRY_AFTER_MS
            if (previous == null || retry) {
                shouldStart = true
                Attempt(failed = false, at = now)
            } else {
                previous
            }
        }
        if (shouldStart) scope.launch { classify(domain) }
    }

    private suspend fun classify(domain: String) {
        val started = SystemClock.elapsedRealtime()
        val verdict = try {
            Net.api().classify(ClassifyRequest(domain))
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            markFailed(domain, "rețea", e)
            return
        } catch (e: HttpException) {
            markFailed(domain, "HTTP ${e.code()}", e)
            return
        } catch (e: SerializationException) {
            markFailed(domain, "răspuns neașteptat", e)
            return
        } catch (e: IllegalArgumentException) {
            markFailed(domain, "domeniu invalid", e)
            return
        }
        val elapsed = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "Clasificare primită în $elapsed ms: ${verdict.action.wire}/${verdict.category.wire}")
        val source = verdict.source
        if (source == null) {
            // Rezerva serverului (pagina nu s-a putut citi sau modelul nu a răspuns): nu e un verdict.
            // Nu se salvează; domeniul rămâne permis și se poate reclasifica mai târziu.
            attempts[domain] = Attempt(failed = true, at = SystemClock.elapsedRealtime())
            return
        }
        apply(domain, verdict, source)
    }

    private suspend fun apply(domain: String, verdict: ClassifyResponse, source: VerdictSource) {
        if (!ShieldRules.normalize(verdict.domain).equals(domain, ignoreCase = true)) {
            Log.w(TAG, "Verdictul primit e pentru alt domeniu; îl ignor")
            return
        }
        when (verdict.action) {
            ShieldAction.BLOCK -> if (verdict.category in MINOR_BLOCKED_CATEGORIES) {
                val entry = ShieldDomain(domain, verdict.category, source, ShieldAction.BLOCK)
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

    private fun markFailed(domain: String, reason: String, error: Throwable) {
        attempts[domain] = Attempt(failed = true, at = SystemClock.elapsedRealtime())
        Log.w(TAG, "Clasificarea a eșuat ($reason): ${error.javaClass.simpleName}")
    }

    companion object {
        private const val TAG = "VatraShield"
        private const val RETRY_AFTER_MS = 60_000L
        private const val MAX_DOMAINS_PER_SESSION = 2_000
    }
}
