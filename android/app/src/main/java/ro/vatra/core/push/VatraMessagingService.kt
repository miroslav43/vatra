package ro.vatra.core.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import ro.vatra.core.model.SignalType

/**
 * Notificările FCM. Mesajul e generic: `{title:"Vatra", body:"Ai o cerere de ajutor" | "O protecție
 * s-a oprit"}`, `data{kind}`; detaliile se citesc din aplicație, după autentificare.
 *
 * - token nou → `POST /devices/push-token`, doar dacă există sesiune;
 * - mesaj primit (aplicația în prim-plan sau mesaj doar cu date) → notificarea generică pe canalul
 *   HELP sau KIDS și reîmprospătarea imediată a inbox-ului și a lui „Copiii mei” (InboxEvents).
 *
 * Când aplicația e în fundal și mesajul are `notification`, îl afișează sistemul pe canalul implicit
 * (help) sau pe cel cerut de server; atingerea deschide MainActivity cu extra-ul `kind`, pe care MainActivity
 * îl duce la inbox, iar pentru KidPush la „Copiii mei” sau la „Familia mea”.
 */
class VatraMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        Log.i(TAG, "Token FCM nou (nu îl logăm)")
        PushRegistration.registerInBackground(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val kind = message.data[KEY_KIND]
        val known = KidPush.isKid(kind) || KidPush.isFamily(kind) || SignalType.entries.any { it.wire == kind }
        Log.i(TAG, "Mesaj FCM primit, kind=${if (known) kind else "necunoscut"}")
        InboxEvents.requestRefresh()
        HelpNotifications.show(applicationContext, kind)
    }

    companion object {
        private const val TAG = "VatraPush"

        /** Cheia din `data` a mesajului FCM; apare și ca extra în intent-ul de deschidere. */
        const val KEY_KIND = "kind"
    }
}
