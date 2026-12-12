package ro.vatra.spike

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Calea (a): înregistrare dintr-un serviciu în prim-plan de tip microfon, pornit din activitate. */
class MicForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val source = AudioSourceOption.fromName(intent?.getStringExtra(EXTRA_SOURCE))
        if (!enterForeground(source)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Recorders.start(this, RecordingHost.SERVICE, source) && !Recorders.isActive(RecordingHost.SERVICE)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Recorders.stopHost(RecordingHost.SERVICE)
        SpikeLog.event("serviciul în prim-plan s-a oprit")
        super.onDestroy()
    }

    private fun enterForeground(source: AudioSourceOption): Boolean = try {
        val notification = Notifications.microphone(this, source)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                Notifications.MIC_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(Notifications.MIC_NOTIFICATION_ID, notification)
        }
        true
    } catch (e: Exception) {
        SpikeLog.error("startForeground (microfon) a eșuat", e)
        false
    }

    companion object {
        private const val EXTRA_SOURCE = "source"

        fun start(context: Context, source: AudioSourceOption) {
            val intent = Intent(context, MicForegroundService::class.java).putExtra(EXTRA_SOURCE, source.name)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MicForegroundService::class.java))
        }
    }
}
