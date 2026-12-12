package ro.vatra.sensors.call

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ro.vatra.app.NotificationChannels
import ro.vatra.sensors.share.ShareActivity

/**
 * Notificările senzorului de apel. Nu conțin numărul apelantului și nici ce s-a spus în apel;
 * avertizarea de rezervă arată doar titlul și explicația primite pentru bunică, pe telefonul ei.
 */
internal object CallNotifications {

    const val LISTENING_ID = 4101
    private const val PROMPT_ID = 4102
    private const val PROBLEM_ID = 4103
    private const val ALERT_ID = 4104

    private const val REQ_STOP = 1
    private const val REQ_OPEN = 2
    private const val REQ_PROMPT = 3
    private const val REQ_ALERT = 4
    private const val TAG = "VatraCallNotif"

    /** Notificarea permanentă a serviciului în prim-plan, cu butonul „Oprește”. */
    fun listening(context: Context, listenOnly: Boolean, stopIntent: Intent): Notification {
        val stop = PendingIntent.getService(context, REQ_STOP, stopIntent, immutable())
        val (title, text) = if (listenOnly) {
            "Vatra urmărește apelul ca să te apere" to "Avertizările apar aici. Microfonul nu este folosit."
        } else {
            "Vatra ascultă apelul ca să te apere" to "Ține apelul pe difuzor. Sunetul nu se salvează nicăieri."
        }
        return NotificationCompat.Builder(context, NotificationChannels.LISTENING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .addAction(0, "Oprește", stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Schimbă textul notificării permanente (de exemplu, din „doar primește” în „ascultă”). */
    fun updateListening(context: Context, notification: Notification) = notify(context, LISTENING_ID, notification)

    /**
     * Rezerva când sistemul nu ne lasă să pornim ascultarea din fundal (Android 12+/14+):
     * o atingere pe notificare pornește serviciul, iar atingerea este o excepție permisă de Android.
     */
    fun postListenPrompt(context: Context, serviceIntent: Intent) {
        val start = PendingIntent.getForegroundService(context, REQ_PROMPT, serviceIntent, immutable())
        val text = "Atinge aici ca Vatra să asculte apelul și să te apere."
        val notification = NotificationCompat.Builder(context, NotificationChannels.HELP)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Apel de la un număr necunoscut")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(start)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        notify(context, PROMPT_ID, notification)
    }

    fun cancelPrompt(context: Context) = NotificationManagerCompat.from(context).cancel(PROMPT_ID)

    /** Ascultarea s-a oprit din cauza unei erori; [message] vine din NetErrors sau e un text fix. */
    fun postProblem(context: Context, message: String) {
        val notification = NotificationCompat.Builder(context, NotificationChannels.HELP)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Vatra nu mai poate asculta apelul")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        notify(context, PROBLEM_ID, notification)
    }

    /** Avertizarea de rezervă (fără overlay): atingerea deschide ecranul mare al avertizării. */
    fun postAlert(context: Context, alert: CallAlert) {
        val open = Intent(context, ShareActivity::class.java)
            .setAction(CallAlerts.ACTION_SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, REQ_ALERT, open, immutable())
        val notification = NotificationCompat.Builder(context, NotificationChannels.HELP)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(alert.headline)
            .setContentText(alert.detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.detail))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        notify(context, ALERT_ID, notification)
    }

    fun cancelAlert(context: Context) = NotificationManagerCompat.from(context).cancel(ALERT_ID)

    private fun notify(context: Context, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notificările nu sunt permise; notificarea $id nu apare")
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Sistemul a refuzat notificarea $id")
        }
    }

    private fun openApp(context: Context): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
            PendingIntent.getActivity(context, REQ_OPEN, launch, immutable())
        }

    private fun immutable(): Int = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
}
