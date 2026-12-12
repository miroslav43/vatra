package ro.vatra.core.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Notificările FCM. STUB din WP-00b; implementarea în WP-C1.
 * Notificarea e generică: `{title:"Vatra", body:"Ai o cerere de ajutor" | "O protecție s-a oprit"}`,
 * `data{kind}`; detaliile se citesc din aplicație, după autentificare.
 */
class VatraMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        // TODO(WP-C1): POST /devices/push-token cu PushTokenRequest(token), doar dacă există sesiune.
        Log.i(TAG, "Token FCM nou (nu îl logăm)")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // TODO(WP-C1): notificare pe canalul NotificationChannels.HELP + reîmprospătarea inbox-ului.
        Log.i(TAG, "Mesaj FCM primit, kind=${message.data["kind"]}")
    }

    private companion object {
        const val TAG = "VatraPush"
    }
}
