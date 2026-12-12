package ro.vatra.tv

import android.os.SystemClock
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidEventIn
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.WATCH_CHUNK_SECONDS
import ro.vatra.core.net.TrustedClock
import java.util.UUID

/**
 * Cronometrul playerului: numără doar cât starea e PLAYING și scoate câte un WATCH la cel mult
 * [WATCH_CHUNK_SECONDS]. Playerul cheamă [tick] la o secundă; un gol mai lung (televizor adormit) nu se numără.
 */
class WatchMeter(private val emit: (KidEventIn) -> Unit) {

    private var item: ItemOut? = null
    private var since: Long? = null
    private var carriedMs = 0L

    /** Secundele numărate, dar nescoase încă. */
    val liveSeconds: Int get() = (carriedMs / 1_000).toInt()

    fun start(next: ItemOut) {
        finish()
        item = next
    }

    fun setPlaying(playing: Boolean) {
        settle()
        since = if (playing) SystemClock.uptimeMillis() else null
    }

    fun tick() {
        settle()
        while (carriedMs >= WATCH_CHUNK_SECONDS * 1_000L) push(WATCH_CHUNK_SECONDS)
    }

    /** Scoate și bucata neîntreagă: la pauză, la final, la ieșire. */
    fun flush() {
        tick()
        if (liveSeconds > 0) push(liveSeconds)
    }

    fun finish() {
        setPlaying(false)
        flush()
        item = null
        carriedMs = 0
    }

    private fun settle() {
        val from = since ?: return
        val now = SystemClock.uptimeMillis()
        carriedMs += (now - from).coerceIn(0, MAX_GAP_MS)
        since = now
    }

    private fun push(seconds: Int) {
        carriedMs -= seconds * 1_000L
        val video = item ?: return
        emit(
            KidEventIn(
                eventId = UUID.randomUUID().toString(),
                kind = KidEventKind.WATCH,
                at = TrustedClock.now().toString(),
                seconds = seconds,
                videoId = video.target,
                channelId = video.channelId?.takeIf(CHANNEL_ID::matches),
            ),
        )
    }

    companion object {
        private const val MAX_GAP_MS = 5_000L
        private val CHANNEL_ID = Regex("^UC[A-Za-z0-9_-]{22}$")
    }
}
