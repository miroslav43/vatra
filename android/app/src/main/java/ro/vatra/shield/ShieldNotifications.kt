package ro.vatra.shield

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
import ro.vatra.app.MainActivity
import ro.vatra.app.NotificationChannels
import ro.vatra.app.Routes
import ro.vatra.core.model.Category

/**
 * Notificările scutului, toate pe canalul NotificationChannels.SHIELD.
 *
 * Domeniul nu apare niciodată în textul unei notificări (nici pe ecranul blocat): stă doar în extra-ul
 * intent-ului, ca ecranul de blocare să-l arate minorului după ce atinge notificarea.
 */
object ShieldNotifications {
    private const val TAG = "VatraShield"

    /**
     * Convenție între benzi: MainActivity citește acest extra (în onCreate și onNewIntent) și navighează
     * la ruta din el, de exemplu `Routes.block(domain, category.wire)`.
     */
    // aceeași valoare ca ro.vatra.app.EXTRA_ROUTE (MainActivity validează ruta)
    const val EXTRA_ROUTE = ro.vatra.app.EXTRA_ROUTE

    const val ONGOING_ID = 4301
    private const val BLOCKED_ID = 4302
    private const val BLOCKED_SUMMARY_ID = 4304

    /**
     * Notificarea de blocare stă în grupul ei, cu un rezumat care deschide același ecran. Fără el, Android 16
     * o strânge cu „Scutul este activ” într-un grup automat, iar atingerea grupului strâns deschide doar
     * aplicația, nu ecranul „Am blocat acest site”.
     */
    private const val GROUP_BLOCKED = "ro.vatra.shield.blocked"
    private const val WARN_ID = 4303

    private const val REQUEST_OPEN_APP = 4310
    private const val REQUEST_BLOCKED_BASE = 0x100000
    private const val REQUEST_HASH_MASK = 0xFFFFF

    /** Notificarea permanentă cât scutul e activ (folosită și pentru startForeground). */
    fun ongoing(context: Context): Notification =
        NotificationCompat.Builder(context, NotificationChannels.SHIELD)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Scutul este activ")
            .setContentText("Blochează site-urile de pariuri și pentru adulți.")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    /** „Am blocat un site · jocuri de noroc”; atingerea deschide ecranul de blocare. */
    fun showBlocked(context: Context, domain: String, category: Category) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_ROUTE, Routes.block(domain, category.wire))
        // requestCode diferit pe domeniu: fiecare notificare își păstrează propriul extra.
        val pending = PendingIntent.getActivity(
            context,
            REQUEST_BLOCKED_BASE + (domain.hashCode() and REQUEST_HASH_MASK),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(context, BLOCKED_SUMMARY_ID, blocked(context, category, pending, summary = true))
        post(context, BLOCKED_ID, blocked(context, category, pending, summary = false))
    }

    private fun blocked(context: Context, category: Category, pending: PendingIntent, summary: Boolean) =
        NotificationCompat.Builder(context, NotificationChannels.SHIELD)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Am blocat un site · ${ShieldTexts.categoryLabel(category)}")
            .setContentText("Atinge ca să vezi de ce și ce poți face.")
            .setContentIntent(pending)
            .setGroup(GROUP_BLOCKED)
            .setGroupSummary(summary)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

    /** Verdict WARN de la server: o notificare blândă, fără blocare și fără domeniu. */
    fun showWarning(context: Context) {
        val notification = NotificationCompat.Builder(context, NotificationChannels.SHIELD)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Site posibil nepotrivit")
            .setContentText("Un site deschis acum pare nepotrivit. Ai grijă ce date dai acolo.")
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        post(context, WARN_ID, notification)
    }

    /** Rezerva când startForeground nu e permis: aceeași notificare, permanentă, dar fără serviciu în prim-plan. */
    fun showOngoingFallback(context: Context) {
        post(context, ONGOING_ID, ongoing(context))
    }

    fun cancelOngoing(context: Context) {
        NotificationManagerCompat.from(context).cancel(ONGOING_ID)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, REQUEST_OPEN_APP, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun post(context: Context, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notificările nu sunt permise; notificarea scutului nu apare")
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            Log.e(TAG, "Sistemul a refuzat notificarea scutului", e)
        }
    }
}
