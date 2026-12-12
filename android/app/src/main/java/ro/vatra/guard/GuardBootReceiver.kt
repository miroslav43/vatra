package ro.vatra.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ro.vatra.shield.ShieldController
import ro.vatra.shield.ShieldVpnService

/**
 * După repornirea telefonului sau după o actualizare, scutul și aplicațiile oprite rămân la fel și până se deschide
 * Vatra. Doar pe telefonul unui copil; scutul pornește doar dacă acordul pentru VPN e dat.
 */
class GuardBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val pending = goAsync() // sesiunea se citește de pe disc
        scope.launch {
            try {
                if (PhoneZone.isKidPhone()) {
                    PhoneSyncWorker.schedule(app)
                    startShield(app)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun startShield(app: Context) {
        try {
            if (ShieldController.prepareIntent(app) != null) return
            val start = Intent(app, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START)
            ContextCompat.startForegroundService(app, start)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Scutul nu a putut porni după repornire (${e.javaClass.simpleName})")
        } catch (e: SecurityException) {
            Log.w(TAG, "Scutul nu a putut porni după repornire (${e.javaClass.simpleName})")
        }
    }

    private companion object {
        const val TAG = "VatraGuard"
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
                Log.e(TAG, "Pornirea după repornire a eșuat (${e.javaClass.simpleName})")
            },
        )
    }
}
