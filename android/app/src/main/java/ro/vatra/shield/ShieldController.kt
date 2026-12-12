package ro.vatra.shield

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pornirea și oprirea scutului (F3), din UI. Implementarea VPN-ului: ShieldVpnService (WP-C3).
 *
 * Folosire din UI (vezi MinorHomeScreen):
 *  1. `ShieldController.prepareIntent(ctx)`; dacă nu e null, se lansează (rememberLauncherForActivityResult)
 *     ca utilizatorul să accepte dialogul de VPN;
 *  2. după RESULT_OK (sau dacă intent-ul era null): `ShieldController.start(ctx)`;
 *  3. starea se citește din `ShieldController.running` (collectAsStateWithLifecycle), iar motivul unei
 *     porniri eșuate, în română, din `ShieldController.lastError`.
 */
object ShieldController {
    private const val TAG = "VatraShield"

    private val runningState = MutableStateFlow(false)
    private val lastErrorState = MutableStateFlow<String?>(null)

    /** true cât timp tunelul VPN este stabilit. Îl actualizează doar ShieldVpnService. */
    val running: StateFlow<Boolean> = runningState.asStateFlow()

    /** De ce nu a pornit scutul ultima dată, pe înțeles; null după o pornire reușită. */
    val lastError: StateFlow<String?> = lastErrorState.asStateFlow()

    /** Intent-ul dialogului de acord pentru VPN, sau null dacă acordul există deja. */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    fun start(context: Context) {
        if (prepareIntent(context) != null) {
            Log.w(TAG, "Scutul nu pornește: lipsește acordul pentru VPN (prepareIntent)")
            lastErrorState.value = "Scutul are nevoie de acordul tău pentru VPN."
            return
        }
        try {
            context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START))
        } catch (e: IllegalStateException) {
            // Pornirea unui serviciu din fundal poate fi refuzată; din UI nu ar trebui să se întâmple.
            Log.e(TAG, "Sistemul a refuzat pornirea scutului", e)
            lastErrorState.value = "Telefonul nu a permis pornirea scutului acum. Deschide Vatra și încearcă din nou."
        }
    }

    fun stop(context: Context) {
        try {
            context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Sistemul a refuzat oprirea scutului", e)
        }
    }

    /** Doar pentru ShieldVpnService. */
    internal fun setRunning(value: Boolean) {
        runningState.value = value
    }

    /** Doar pentru ShieldVpnService. */
    internal fun setLastError(message: String?) {
        lastErrorState.value = message
    }
}
