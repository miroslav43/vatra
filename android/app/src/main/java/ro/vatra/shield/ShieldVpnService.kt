package ro.vatra.shield

import android.content.Intent
import android.net.VpnService
import android.util.Log

/**
 * VPN local doar pentru DNS (F3). STUB din WP-00b; implementarea în WP-C3:
 *  - rută doar spre serverul DNS virtual (restul traficului nu trece prin tunel);
 *  - domeniu blocat → NXDOMAIN; restul → socket protejat cu protect();
 *  - domeniu suspect → POST /shield/classify în fundal;
 *  - notificare permanentă pe canalul NotificationChannels.SHIELD cât scutul e activ;
 *  - onRevoke / oprire → ShieldController.setRunning(false) + POST /shield/status {active:false} prin coadă.
 *
 * Tipul de serviciu în prim-plan din manifest este `systemExempted` (Android 14+ îl permite aplicațiilor VPN
 * cu app-op-ul ACTIVATE_VPN, primit la acordul din VpnService.prepare()). Chemați
 * startForeground(…, FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) doar DUPĂ ce establish() a reușit, în
 * try/catch(SecurityException); dacă aruncă, rămâneți pe notificarea permanentă simplă (sistemul ține
 * oricum VpnService-ul activ cât tunelul e stabilit). Vezi docs/plans/INTERFACES-android.md.
 */
class ShieldVpnService : VpnService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // TODO(WP-C3): Builder().addAddress(...).addDnsServer(...).addRoute(dns, 32).establish()
                Log.i(TAG, "Pornirea scutului nu este implementată încă (WP-C3)")
                ShieldController.setRunning(false)
                stopSelf()
            }
            ACTION_STOP -> {
                ShieldController.setRunning(false)
                stopSelf()
            }
            else -> Log.w(TAG, "Acțiune necunoscută pentru scut")
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        // Alt VPN a pornit sau utilizatorul a oprit VPN-ul din setări.
        ShieldController.setRunning(false)
        // TODO(WP-C3): POST /shield/status {active:false} prin WorkManager.
        super.onRevoke()
    }

    override fun onDestroy() {
        ShieldController.setRunning(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VatraShield"
        const val ACTION_START = "ro.vatra.shield.START"
        const val ACTION_STOP = "ro.vatra.shield.STOP"
    }
}
