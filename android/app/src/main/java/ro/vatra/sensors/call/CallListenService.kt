package ro.vatra.sensors.call

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ro.vatra.app.NotificationChannels

/**
 * Ascultarea apelului pe difuzor (F1): serviciu în prim-plan de tip microfon, cu notificare vizibilă.
 * STUB din WP-00b; implementarea în WP-D2 (AudioRecord 16 kHz mono PCM16 → WebSocket
 * Net.wsRequest("companion/call"), mesajele warning / help_offer / help_sent).
 *
 * Stub-ul doar intră în prim-plan cu notificarea și așteaptă `stop`.
 */
class CallListenService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                // Android 10 nu are tipul „microphone”.
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Nu pot porni ascultarea: lipsește permisiunea de microfon", e)
            stopSelf()
            return START_NOT_STICKY
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Nu pot porni ascultarea din fundal", e)
            stopSelf()
            return START_NOT_STICKY
        }
        // TODO(WP-D2): AudioRecord (sursa găsită în S1) + WebSocket; call_started / call_ended.
        return START_NOT_STICKY
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, NotificationChannels.LISTENING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Vatra ascultă apelul")
            .setContentText("Te avertizez dacă cineva încearcă o fraudă.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    companion object {
        private const val TAG = "VatraCallListen"
        private const val NOTIFICATION_ID = 4101

        /**
         * Pornește ascultarea. Nu face nimic (și loghează) dacă RECORD_AUDIO nu e acordată:
         * un serviciu de tip microfon fără permisiune ar arunca SecurityException.
         */
        fun start(context: Context) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "RECORD_AUDIO nu e acordată; ascultarea nu pornește")
                return
            }
            try {
                ContextCompat.startForegroundService(context, Intent(context, CallListenService::class.java))
            } catch (e: IllegalStateException) {
                // Android 12+: pornirea unui serviciu în prim-plan din fundal poate fi refuzată.
                Log.e(TAG, "Pornirea ascultării a fost refuzată de sistem", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallListenService::class.java))
        }
    }
}
