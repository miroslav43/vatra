package ro.vatra.guard.messages

import android.os.SystemClock
import ro.vatra.core.model.MAX_MESSAGES

/**
 * Ultimele mesaje primite de la fiecare om, ca un mesaj suspect să poată fi citit împreună cu cele dinaintea lui.
 *
 * Doar în memoria telefonului: nimic pe disc, nimic în loguri. Cel mult [MAX_MESSAGES] mesaje de la un om, cel mult
 * [MAX_CHATS] conversații și cel mult 24 de ore. Se golește când verificarea se oprește.
 */
internal object MessageMemory {

    private const val MAX_CHATS = 50
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    /** O notificare actualizată aduce din nou până la 25 de mesaje: ținem minte mai multe decât atât, doar ca amprentă. */
    private const val MAX_SEEN = 60

    private class Remembered(val text: String, val at: Long)

    private class History {
        val messages = ArrayDeque<Remembered>()

        /** Amprenta textului → când l-am văzut. */
        val seen = LinkedHashMap<Int, Long>()
    }

    /** În ordinea folosirii: conversația uitată prima e cea mai veche. */
    private val chats = object : LinkedHashMap<Chat, History>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Chat, History>?): Boolean = size > MAX_CHATS
    }

    /**
     * Ține minte un mesaj.
     * @return ultimele mesaje ale omului acesta, cu cel de acum la final; null dacă mesajul a mai fost văzut.
     */
    @Synchronized
    fun remember(chat: Chat, text: String): List<String>? {
        forgetOld()
        val now = SystemClock.elapsedRealtime()
        val entry = chats.getOrPut(chat) { History() }
        val print = text.hashCode()
        if (entry.seen.containsKey(print)) return null
        entry.seen[print] = now
        while (entry.seen.size > MAX_SEEN) entry.seen.remove(entry.seen.keys.first())
        entry.messages.addLast(Remembered(text, now))
        while (entry.messages.size > MAX_MESSAGES) entry.messages.removeFirst()
        return entry.messages.map { it.text }
    }

    @Synchronized
    fun forgetOld() {
        val oldest = SystemClock.elapsedRealtime() - MAX_AGE_MS
        chats.values.forEach { entry ->
            entry.messages.removeAll { it.at < oldest }
            entry.seen.values.removeAll { it < oldest }
        }
        chats.values.removeAll { it.seen.isEmpty() }
    }

    @Synchronized
    fun clear() = chats.clear()
}
