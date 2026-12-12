package ro.vatra.spike

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** Pornește jurnalul și urmărirea modului audio cât trăiește procesul (ținut viu de accesibilitate sau de serviciu). */
class SpikeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SpikeLog.init(this)
        SpikeLog.event("proces pornit: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        Notifications.createChannel(this)
        AudioModeWatcher.start(this)
    }
}

object Notifications {
    const val CHANNEL_ID = "spike_mic"
    const val MIC_NOTIFICATION_ID = 1

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun microphone(context: Context, source: AudioSourceOption): Notification {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Vatra spike: ascult microfonul (${source.name})")
            .setContentText("Se măsoară doar nivelul sunetului; nimic nu se salvează.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }
}
