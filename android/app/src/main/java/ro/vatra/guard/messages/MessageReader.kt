package ro.vatra.guard.messages

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import ro.vatra.core.model.MAX_MESSAGES
import ro.vatra.core.model.MAX_MESSAGE_CHARS

/** O conversație cu un singur om: într-un grup, fiecare om are conversația lui. */
internal data class Chat(val app: String, val thread: String, val sender: String)

/** Un mesaj primit. [sender]: numele din notificare, cel mult 100 de caractere. */
internal class Incoming(val chat: Chat, val sender: String, val group: Boolean, val text: String)

/**
 * Citește mesajele dintr-o notificare. Doar pe cele primite: ce a scris copilul se sare aici, înainte de orice altceva,
 * ca să nu ajungă nici măcar în memorie.
 */
internal object MessageReader {

    private const val MAX_SENDER_CHARS = 100

    /** Nu știm cine a scris. Fără litere și cifre, serverul îl ia drept îndoială: doar copilul vede ajutorul. */
    private const val UNKNOWN_SENDER = "?"

    /** „3 mesaje noi” în loc de un nume. */
    private val COUNTER =
        Regex("^\\d+\\s+(?:de\\s+)?(?:mesaje?|messages?|new|chats?|conversații)\\b.*", RegexOption.IGNORE_CASE)

    /** „Tu: vin imediat”, în aplicațiile care nu spun altfel cine a scris. */
    private val OWN_LINE = Regex("^(?:tu|eu|dvs\\.?|you|me)\\s*:", RegexOption.IGNORE_CASE)

    fun read(sbn: StatusBarNotification): List<Incoming> {
        val notification = sbn.notification ?: return emptyList()
        val isSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isSummary || sbn.isOngoing) return emptyList()
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        return if (style != null) fromStyle(sbn, notification, style) else fromTexts(sbn, notification)
    }

    private fun fromStyle(
        sbn: StatusBarNotification,
        notification: Notification,
        style: NotificationCompat.MessagingStyle,
    ): List<Incoming> {
        val thread = notification.shortcutId ?: style.conversationTitle?.toString() ?: threadOf(sbn)
        val found = mutableListOf<Incoming>()
        for (message in style.messages) {
            // Fără om sau fără nume: așa apar mesajele scrise chiar de pe telefonul acesta.
            val person = message.person ?: continue
            val name = person.name?.toString()?.trim().orEmpty()
            if (name.isEmpty() || isMe(person, style.user)) continue
            val chat = Chat(sbn.packageName, thread, person.key ?: name)
            pieces(message.text).forEach { text ->
                found += Incoming(chat, name.take(MAX_SENDER_CHARS), style.isGroupConversation, text)
            }
        }
        return found
    }

    private fun isMe(person: Person, me: Person): Boolean {
        val key = person.key
        val mine = me.key
        if (key != null && mine != null) return key == mine
        return person.name?.toString() == me.name?.toString()
    }

    /** Plasa de siguranță, pentru aplicațiile care trimit doar un titlu și un text. */
    private fun fromTexts(sbn: StatusBarNotification, notification: Notification): List<Incoming> {
        val extras = notification.extras ?: return emptyList()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val sender = if (title.isEmpty() || COUNTER.matches(title)) UNKNOWN_SENDER else title.take(MAX_SENDER_CHARS)
        val chat = Chat(sbn.packageName, notification.shortcutId ?: threadOf(sbn), sender)
        val group = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.filterNotNull().orEmpty()
        val whole = extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        val texts: List<CharSequence> = if (lines.isNotEmpty()) lines else listOfNotNull(whole)
        return texts.filterNot { OWN_LINE.containsMatchIn(it.trim()) }
            .flatMap { pieces(it) }
            .map { Incoming(chat, sender, group, it) }
    }

    private fun threadOf(sbn: StatusBarNotification): String = sbn.tag ?: sbn.id.toString()

    /** Serverul primește cel mult [MAX_MESSAGE_CHARS] pe mesaj: unul lung se împarte, ca finalul lui să fie citit și el. */
    private fun pieces(text: CharSequence?): List<String> =
        text?.toString()?.trim().orEmpty()
            .chunked(MAX_MESSAGE_CHARS)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_MESSAGES)
}
