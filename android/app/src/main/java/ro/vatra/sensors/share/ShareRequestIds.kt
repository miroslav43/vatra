package ro.vatra.sensors.share

import android.os.SystemClock
import java.security.MessageDigest
import java.util.UUID

/**
 * request_id-ul cererii „Cere părerea” pentru un mesaj partajat.
 *
 * - Pe server pleacă doar un id aleator: din el nu se poate ghici ce mesaj a fost partajat.
 * - Același mesaj (spațiile normalizate), de la același om, partajat din nou în [WINDOW_MS],
 *   cu sau fără rețea, primește același id, deci serverul deschide un singur incident.
 * - După fereastră, același mesaj deschide o cerere nouă (nu reia una veche, poate închisă).
 *
 * Legătura mesaj → id stă doar în memoria procesului, sub forma unui hash local, niciodată
 * pe disc sau pe server. Dacă sistemul oprește aplicația între două partajări, a doua primește
 * un id nou (două cereri): un caz rar, acceptat.
 */
object ShareRequestIds {
    private const val WINDOW_MS = 10 * 60 * 1000L // ca memoria incidentului de pe server
    private const val MAX_ENTRIES = 32

    private data class Entry(val requestId: String, val createdAt: Long)

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun forMessage(memberId: String, text: String, now: Long = SystemClock.elapsedRealtime()): String {
        val key = localKey(memberId, text)
        val known = entries[key]
        if (known != null && now - known.createdAt < WINDOW_MS) return known.requestId
        val fresh = Entry(newRequestId(), now)
        entries.remove(key)
        entries[key] = fresh
        trim(now)
        return fresh.requestId
    }

    private fun trim(now: Long) {
        entries.entries.removeAll { now - it.value.createdAt >= WINDOW_MS }
        while (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
    }

    private fun localKey(memberId: String, text: String): String {
        val normalized = text.trim().replace(SPACES, " ")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$memberId\u0000$normalized".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun newRequestId(): String = "req_" + UUID.randomUUID().toString().replace("-", "")

    private val SPACES = Regex("\\s+")
}
