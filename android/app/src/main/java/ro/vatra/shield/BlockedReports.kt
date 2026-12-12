package ro.vatra.shield

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.vatra.core.model.EVENTS_PER_BATCH
import ro.vatra.core.model.KidEventIn
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidEventsRequest
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall
import java.time.Instant
import java.util.UUID

/**
 * Încercările blocate de scut, trimise tutorelui (`POST /me/kid/events`, BLOCKED) DOAR dacă zona copilului e
 * pornită și copilul a citit informarea. Altfel nu se trimite și nu se ține minte nimic: ce s-a blocat înainte
 * de „Am înțeles” nu pleacă nici mai târziu.
 *
 * Cel mult o dată pe domeniu pe oră, dintr-o coadă mică din memorie. Are scopul ei: o eroare de aici nu ajunge
 * la scut. Domeniile nu se loghează.
 */
object BlockedReports {
    private const val TAG = "VatraKidZone"
    private const val REPEAT_WINDOW_MS = 60 * 60 * 1000L
    private const val ZONE_CHECK_MS = 10 * 60 * 1000L
    private const val RETRY_MS = 5 * 60 * 1000L
    private const val REMEMBERED_DOMAINS = 200
    private const val SERVER_ERROR = 500
    private const val CONFLICT = 409

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Încercările blocate nu au putut fi trimise (${e.javaClass.simpleName})")
        },
    )
    private val lock = Mutex()
    private val queue = ArrayDeque<KidEventIn>()
    private var retry: Job? = null
    private var zoneCheckedAt: Long? = null

    /** Domeniu → momentul ultimei raportări. Doar în memorie. */
    private val reportedAt = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > REMEMBERED_DOMAINS
    }

    /** Chemată de ShieldVpnService la fiecare blocare; se întoarce imediat. */
    fun onBlocked(context: Context, domain: String) {
        val app = context.applicationContext
        val at = Instant.now()
        scope.launch {
            lock.withLock {
                if (!mayReport(app)) return@withLock
                val now = SystemClock.elapsedRealtime()
                val last = reportedAt[domain]
                if (last != null && now - last < REPEAT_WINDOW_MS) return@withLock
                reportedAt.remove(domain) // la coadă, ca domeniile recente să fie uitate ultimele
                reportedAt[domain] = now
                if (queue.size >= EVENTS_PER_BATCH) queue.removeFirst()
                queue.addLast(
                    KidEventIn(
                        eventId = UUID.randomUUID().toString(),
                        kind = KidEventKind.BLOCKED,
                        at = at.toString(),
                        domain = domain,
                    ),
                )
                flush(app)
            }
        }
    }

    /** Zona pornită și informarea citită. Cât nu știm asta, întreabă serverul cel mult o dată la 10 minute. */
    private suspend fun mayReport(app: Context): Boolean {
        if (KidZone.current(app)?.noticeSeen == true) return true
        queue.clear()
        val now = SystemClock.elapsedRealtime()
        val checked = zoneCheckedAt
        if (checked != null && now - checked < ZONE_CHECK_MS) return false
        zoneCheckedAt = now
        KidZone.refresh(app)
        return KidZone.current(app)?.noticeSeen == true
    }

    /** Se cheamă cu [lock] luat. Fără rețea sau cu serverul căzut, coada rămâne și se reîncearcă. */
    private suspend fun flush(app: Context) {
        if (queue.isEmpty()) return
        val batch = queue.toList()
        when (val result = uiCall(TAG, "încercările blocate (${batch.size})") { Net.kids().sendEvents(KidEventsRequest(batch)) }) {
            is UiResult.Ok -> queue.clear()
            is UiResult.Error -> {
                val code = result.httpCode
                if (code == null || code >= SERVER_ERROR) {
                    scheduleRetry(app)
                } else {
                    queue.clear()
                    // Zona a fost ștearsă sau informarea are altă versiune: aflăm starea de acum.
                    if (code == CONFLICT) KidZone.refresh(app)
                }
            }
        }
    }

    private fun scheduleRetry(app: Context) {
        if (retry?.isActive == true) return
        retry = scope.launch {
            delay(RETRY_MS)
            lock.withLock {
                retry = null
                if (mayReport(app)) flush(app)
            }
        }
    }
}
