package ro.vatra.guard.messages

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import ro.vatra.core.model.MessageCheck
import ro.vatra.core.model.MessageSign
import ro.vatra.core.net.Net
import ro.vatra.guard.PhoneZone
import ro.vatra.shield.KidZone
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * Trimite la verificat ce au recunoscut regulile (`POST /me/kid/messages`) și arată cardul, dacă vine unul.
 *
 * Fără răspuns nu se întâmplă nimic pe ascuns: copilul nu e speriat degeaba și nu se scrie nicăieri că a fost ceva. Mai
 * încearcă de câteva ori, doar din memorie, apoi renunță. Cel mult o verificare la 30 de secunde pe conversație.
 */
internal class MessageChecks(private val context: Context) {

    private class Waiting(val chat: Chat, val check: MessageCheck, val attempt: Int, val dueAt: Long) {

        /** [other] e deja printre mesajele de aici: o singură verificare ajunge pentru amândouă. */
        fun covers(other: Waiting): Boolean = chat == other.chat && other.check.messages.last() in check.messages

        fun withSigns(more: List<MessageSign>) =
            Waiting(chat, check.copy(signs = (check.signs + more).distinct()), attempt, dueAt)
    }

    private val waiting = ArrayDeque<Waiting>()

    /** Conversația → ultima verificare. */
    private val checkedAt = HashMap<Pair<String, String>, Long>()
    private var pausedUntil = 0L
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun submit(chat: Chat, check: MessageCheck) {
        put(Waiting(chat, check, attempt = 0, dueAt = now()))
        wake.trySend(Unit)
    }

    /** Trimite pe rând, cât ține serviciul. */
    suspend fun run() {
        while (true) {
            val wait = waitMs()
            when {
                wait == null -> wake.receive()
                wait > 0 -> withTimeoutOrNull(wait) { wake.receive() }
                else -> takeDue()?.let { send(it) }
            }
        }
    }

    private suspend fun send(item: Waiting) {
        // Poate au trecut minute de la mesaj: între timp verificarea s-a putut opri.
        if (!MessageGuard.mayRead(context)) {
            clear()
            return
        }
        when (val result = uiCall(TAG, "verificarea unui mesaj") { Net.kids().checkMessages(item.check) }) {
            is UiResult.Ok -> result.value.help?.let { card -> WarningNotice.show(context, card) }
            is UiResult.Error -> onError(item, result.httpCode)
        }
    }

    private suspend fun onError(item: Waiting, code: Int?) {
        when {
            code == null || code >= SERVER_ERROR -> retry(item)
            code == TOO_MANY -> {
                pause()
                retry(item)
            }
            // Verificarea e oprită sau informarea trebuie citită din nou: nu insistăm, aflăm starea de acum.
            code == FORBIDDEN || code == CONFLICT -> {
                clear()
                KidZone.refresh(context)
                PhoneZone.refresh(context)
            }
        }
    }

    private fun retry(item: Waiting) {
        val pause = RETRY_MS.getOrNull(item.attempt) ?: return
        put(Waiting(item.chat, item.check, item.attempt + 1, now() + pause))
    }

    @Synchronized
    private fun put(item: Waiting) {
        val newer = waiting.indexOfFirst { it.covers(item) }
        if (newer >= 0) {
            waiting[newer] = waiting[newer].withSigns(item.check.signs)
            return
        }
        val older = waiting.filter { item.covers(it) }
        waiting.removeAll(older)
        waiting.addLast(item.withSigns(older.flatMap { it.check.signs }))
        while (waiting.size > MAX_WAITING) waiting.removeFirst()
    }

    /** Cât mai e până la următoarea verificare; null = nu e nimic de trimis. */
    @Synchronized
    private fun waitMs(): Long? = waiting.minOfOrNull { dueAt(it) }?.let { it - now() }

    @Synchronized
    private fun takeDue(): Waiting? {
        val time = now()
        val item = waiting.filter { dueAt(it) <= time }.minByOrNull { dueAt(it) } ?: return null
        waiting.remove(item)
        checkedAt.values.removeAll { time - it > MIN_GAP_MS }
        checkedAt[conversation(item)] = time
        return item
    }

    private fun dueAt(item: Waiting): Long {
        val afterLast = checkedAt[conversation(item)]?.plus(MIN_GAP_MS) ?: 0L
        return maxOf(item.dueAt, pausedUntil, afterLast)
    }

    /** Într-un grup, limita e a grupului întreg, nu a fiecărui om. */
    private fun conversation(item: Waiting): Pair<String, String> = item.chat.app to item.chat.thread

    @Synchronized
    private fun pause() {
        pausedUntil = now() + PAUSE_MS
    }

    @Synchronized
    private fun clear() = waiting.clear()

    private fun now(): Long = SystemClock.elapsedRealtime()

    private companion object {
        const val TAG = "VatraMessages"
        const val MIN_GAP_MS = 30_000L
        const val PAUSE_MS = 5 * 60 * 1000L
        const val MAX_WAITING = 10
        const val SERVER_ERROR = 500
        const val TOO_MANY = 429
        const val CONFLICT = 409
        const val FORBIDDEN = 403

        /** Cinci încercări în jumătate de oră, apoi mesajul se uită. */
        val RETRY_MS = listOf(1, 3, 6, 10, 10).map { it * 60_000L }
    }
}
