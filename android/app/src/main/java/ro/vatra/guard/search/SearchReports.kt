package ro.vatra.guard.search

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.vatra.core.Session
import ro.vatra.core.model.EVENTS_PER_BATCH
import ro.vatra.core.model.HelpCard
import ro.vatra.core.model.KidEventIn
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidEventsRequest
import ro.vatra.core.net.Net
import ro.vatra.guard.PhoneZone
import ro.vatra.guard.messages.WarningNotice
import ro.vatra.shield.KidZone
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall
import java.time.Instant
import java.util.UUID

/**
 * Trimite căutările (`POST /me/kid/events`, SEARCH), dintr-o coadă mică din memorie. Serverul hotărăște ce se salvează:
 * o căutare prin care copilul cere ajutor nu se salvează, iar el vede pe loc cardul cu 116 111.
 *
 * Fiecare căutare ține minte al cui e: dacă pe telefon intră alt copil cât ea așteaptă rețeaua, se uită, nu pleacă pe
 * contul lui.
 */
internal class SearchReports(private val context: Context, private val scope: CoroutineScope) {

    private class Waiting(val kidId: String, val event: KidEventIn)

    private val lock = Mutex()
    private val queue = ArrayDeque<Waiting>()
    private var retry: Job? = null

    suspend fun add(query: String) {
        val kidId = Session.member()?.id ?: return
        val event = KidEventIn(
            eventId = UUID.randomUUID().toString(),
            kind = KidEventKind.SEARCH,
            at = Instant.now().toString(),
            query = query,
        )
        val help = lock.withLock {
            if (queue.size >= EVENTS_PER_BATCH) queue.removeFirst()
            queue.addLast(Waiting(kidId, event))
            flush()
        }
        show(help)
    }

    /** Se cheamă cu [lock] luat. Fără rețea sau cu serverul căzut, coada rămâne și se reîncearcă. */
    private suspend fun flush(): HelpCard? {
        val me = Session.member()?.id
        queue.removeAll { it.kidId != me }
        if (queue.isEmpty()) return null
        val batch = queue.map { it.event }
        val result = uiCall(TAG, "căutările (${batch.size})") { Net.kids().sendEvents(KidEventsRequest(batch)) }
        return when (result) {
            is UiResult.Ok -> {
                queue.clear()
                result.value.help
            }
            is UiResult.Error -> {
                onError(result.httpCode)
                null
            }
        }
    }

    private suspend fun onError(code: Int?) {
        if (code == null || code >= SERVER_ERROR) {
            retryLater()
            return
        }
        queue.clear()
        // Zona s-a închis sau informarea are altă versiune: aflăm starea de acum.
        if (code == CONFLICT || code == FORBIDDEN) {
            KidZone.refresh(context)
            PhoneZone.refresh(context)
        }
    }

    private fun retryLater() {
        if (retry?.isActive == true) return
        retry = scope.launch {
            delay(RETRY_MS)
            val help = lock.withLock {
                retry = null
                if (ChromeSearch.mayRead(context)) {
                    flush()
                } else {
                    queue.clear()
                    null
                }
            }
            show(help)
        }
    }

    private fun show(card: HelpCard?) {
        if (card != null) scope.launch { WarningNotice.show(context, card) }
    }

    private companion object {
        const val TAG = "VatraSearch"
        const val RETRY_MS = 2 * 60 * 1000L
        const val SERVER_ERROR = 500
        const val CONFLICT = 409
        const val FORBIDDEN = 403
    }
}
