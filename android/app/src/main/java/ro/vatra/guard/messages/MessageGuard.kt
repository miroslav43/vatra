package ro.vatra.guard.messages

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.util.Log
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.guard.PhoneZone
import ro.vatra.shield.KidZone

/**
 * Pornește și oprește recunoașterea mesajelor periculoase (docs/plans/WP-K2-telefon.md, „Mesajele”).
 *
 * Serviciul e oprit în manifest. Cât e oprit, nici nu apare în setările telefonului, la accesul la notificări: pe
 * telefonul unui adult nimeni nu îl poate porni din greșeală. Îl pornește doar răspunsul serverului, pentru un copil.
 */
object MessageGuard {
    private const val TAG = "VatraMessages"

    /** [enabled]: un tutore a pornit verificarea pentru copilul acestui telefon. Chemată din nou, nu schimbă nimic. */
    fun sync(context: Context, enabled: Boolean) {
        if (BuildConfig.TV) return // serviciul e scos din manifestul televizorului
        if (!enabled) MessageMemory.clear()
        val app = context.applicationContext
        val service = component(app)
        try {
            val state = app.packageManager.getComponentEnabledSetting(service)
            if ((state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) == enabled) return
            val wanted = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            app.packageManager.setComponentEnabledSetting(service, wanted, PackageManager.DONT_KILL_APP)
            // Cu accesul dat mai demult, sistemul nu leagă singur mereu serviciul după o oprire.
            if (enabled) NotificationListenerService.requestRebind(service)
            Log.i(TAG, "Verificarea mesajelor: ${if (enabled) "pornită" else "oprită"}")
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Serviciul de mesaje lipsește din aplicație (${e.javaClass.simpleName})")
        } catch (e: SecurityException) {
            Log.e(TAG, "Telefonul nu lasă schimbarea serviciului de mesaje (${e.javaClass.simpleName})")
        }
    }

    /** Accesul la notificări, dat de om din setări chiar pentru serviciul acesta. */
    fun hasAccess(context: Context): Boolean {
        if (BuildConfig.TV) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.isNotificationListenerAccessGranted(component(context))
    }

    /** Are voie Vatra să citească acum un mesaj? Orice „nu știm” înseamnă nu. */
    internal suspend fun mayRead(context: Context): Boolean =
        Session.member()?.isMinor == true &&
            KidZone.current(context)?.noticeSeen == true &&
            PhoneZone.current(context)?.messagesEnabled == true

    private fun component(context: Context) = ComponentName(context, MessageGuardService::class.java)
}
