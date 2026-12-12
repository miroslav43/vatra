package ro.vatra.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import ro.vatra.shield.ShieldController
import ro.vatra.shield.ShieldVpnService

/**
 * După repornirea televizorului, YouTube-ul obișnuit rămâne închis și până se deschide Vatra. Doar pentru un
 * televizor conectat, după informare și cu acordul VPN dat.
 */
class TvBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (TvStore(context).policy()?.noticeSeen != true || ShieldController.prepareIntent(context) != null) return
        val start = Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START)
        try {
            ContextCompat.startForegroundService(context, start)
        } catch (e: IllegalStateException) {
            Log.w("VatraTv", "Scutul nu a putut porni după repornire (${e.javaClass.simpleName})")
        } catch (e: SecurityException) {
            Log.w("VatraTv", "Scutul nu a putut porni după repornire (${e.javaClass.simpleName})")
        }
    }
}
