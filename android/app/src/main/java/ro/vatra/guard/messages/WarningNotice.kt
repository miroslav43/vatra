package ro.vatra.guard.messages

import android.Manifest
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import ro.vatra.app.NotificationChannels
import ro.vatra.core.model.HelpCard

/**
 * Aduce avertismentul în fața copilului: direct pe ecran, dacă telefonul lasă, altfel printr-o notificare.
 *
 * Notificarea nu spune despre ce e vorba: o poate vedea oricine se uită la telefon, chiar cel care a scris mesajul.
 */
internal object WarningNotice {
    private const val TAG = "VatraMessages"
    private const val NOTIFICATION_ID = 4501
    private const val OPEN_CHECK_MS = 3_000L

    suspend fun show(context: Context, card: HelpCard) {
        val open = WarningActivity.intentFor(context, card)
        if (Settings.canDrawOverlays(context) && opens(context, open)) return
        notify(context, open)
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    /** Unele telefoane refuză fără nicio eroare un ecran pornit din fundal: ne uităm dacă s-a deschis cu adevărat. */
    private suspend fun opens(context: Context, open: Intent): Boolean {
        val before = SystemClock.elapsedRealtime()
        try {
            context.startActivity(open)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Avertismentul nu se poate deschide (${e.javaClass.simpleName})")
            return false
        } catch (e: SecurityException) {
            Log.w(TAG, "Telefonul nu lasă deschiderea avertismentului (${e.javaClass.simpleName})")
            return false
        }
        delay(OPEN_CHECK_MS)
        return WarningActivity.openedAt >= before
    }

    private fun notify(context: Context, open: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notificările nu sunt permise; avertismentul nu apare")
            return
        }
        NotificationChannels.createWarning(context)
        val pending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, NotificationChannels.WARNING)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Vatra")
            .setContentText("Citește asta când nu e nimeni lângă tine.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.e(TAG, "Sistemul a refuzat avertismentul (${e.javaClass.simpleName})")
        }
    }
}
