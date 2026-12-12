package ro.vatra.guard.messages

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ro.vatra.core.model.MessageCheck

/**
 * Caută mesaje periculoase în notificările aplicațiilor de mesaje, doar pe telefonul unui copil (WP-K2, „Mesajele”).
 *
 * Textul rămâne pe telefon, în memorie. Pleacă doar un mesaj în care [MessageRules] recunoaște ceva, cu cel mult cinci
 * dinaintea lui de la același om. Mesajele scrise de copil nu se citesc (vezi [MessageReader]).
 *
 * Android 15 ascunde singur unele notificări, de exemplu codurile: aici ajung fără text, deci nu se recunoaște nimic.
 */
class MessageGuardService : NotificationListenerService() {

    private var scope: CoroutineScope? = null
    private var posted: Channel<StatusBarNotification>? = null

    /** Serviciul e legat de sistem: de acum vin notificările. Sistemul cheamă totul pe firul principal. */
    override fun onListenerConnected() {
        stopWatching()
        val app = applicationContext
        val queue = Channel<StatusBarNotification>(MAX_WAITING, BufferOverflow.DROP_OLDEST)
        val checks = MessageChecks(app)
        val watching = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        // Una câte una, în ordinea în care au venit: ordinea mesajelor contează.
        watching.launch { for (sbn in queue) guarded("Citirea unei notificări") { read(app, sbn, checks) } }
        watching.launch { while (true) guarded("Verificarea mesajelor") { checks.run() } }
        watching.launch {
            while (true) {
                delay(FORGET_EVERY_MS)
                MessageMemory.forgetOld()
            }
        }
        posted = queue
        scope = watching
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !MessageApps.isWatched(this, sbn.packageName)) return
        posted?.trySend(sbn)
    }

    override fun onListenerDisconnected() = stopWatching()

    override fun onDestroy() {
        stopWatching()
        super.onDestroy()
    }

    private fun stopWatching() {
        scope?.cancel()
        scope = null
        posted = null
        MessageMemory.clear()
    }

    private suspend fun read(app: Context, sbn: StatusBarNotification, checks: MessageChecks) {
        // Înainte de a citi vreun text: copil, informare citită, verificare pornită.
        if (!MessageGuard.mayRead(app)) {
            MessageMemory.clear()
            return
        }
        MessageReader.read(sbn).forEach { message ->
            val recent = MessageMemory.remember(message.chat, message.text) ?: return@forEach
            val signs = MessageRules.signs(recent.last(), recent.dropLast(1))
            if (signs.isNotEmpty()) {
                checks.submit(
                    message.chat,
                    MessageCheck(
                        app = message.chat.app,
                        sender = message.sender,
                        group = message.group,
                        signs = signs.toList(),
                        messages = recent,
                    ),
                )
            }
        }
    }

    /** O notificare stricată sau o eroare neașteptată nu oprește restul. */
    private suspend fun guarded(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Notificările vin de la alte aplicații și pot arunca orice la citire. Mesajul erorii poate conține text.
            Log.e(TAG, "$what nu a reușit (${e.javaClass.simpleName})")
        }
    }

    private companion object {
        const val TAG = "VatraMessages"
        const val MAX_WAITING = 64
        const val FORGET_EVERY_MS = 60 * 60 * 1000L
    }
}
