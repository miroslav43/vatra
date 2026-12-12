package ro.vatra.core.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ro.vatra.app.MainActivity
import ro.vatra.app.NotificationChannels
import ro.vatra.app.Routes
import ro.vatra.core.model.SignalType

/**
 * Notificarea GENERICĂ pentru omul de sprijin (00-MASTER §3): titlul „Vatra” și „Ai o cerere de ajutor”
 * sau „O protecție s-a oprit”. Fără nume, situație sau conținut; detaliile se citesc din aplicație.
 * Atingerea deschide MainActivity pe inbox (EXTRA_ROUTE = helperInbox).
 */
object HelpNotifications {

    private const val TAG = "VatraPush"
    private const val TITLE = "Vatra"
    private const val HELP_NOTIFICATION_ID = 5101
    private const val SHIELD_NOTIFICATION_ID = 5102
    private const val PROPOSAL_NOTIFICATION_ID = 5103

    fun show(context: Context, kind: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notificările nu sunt permise; inbox-ul se vede doar din aplicație")
            return
        }
        val isShield = kind == SignalType.SHIELD_STATUS.wire
        val isProposal = kind == SignalType.PROPOSAL.wire
        val notificationId = when {
            isShield -> SHIELD_NOTIFICATION_ID
            isProposal -> PROPOSAL_NOTIFICATION_ID
            else -> HELP_NOTIFICATION_ID
        }
        // Fără nume în notificare (ca pe server): numele se vede doar în aplicație.
        val body = when {
            isShield -> "O protecție s-a oprit"
            isProposal -> "Cineva din familie vrea să vorbiți"
            else -> "Ai o cerere de ajutor"
        }
        val openInbox = PendingIntent.getActivity(
            context,
            notificationId,
            MainActivity.intentFor(context, Routes.helperInbox),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, NotificationChannels.HELP)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(TITLE)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openInbox)
            .build()
        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }
}
