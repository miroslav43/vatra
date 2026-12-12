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
 * Folosire din UI:
 *  1. `ShieldController.prepareIntent(ctx)`; dacă nu e null, se lansează (rememberLauncherForActivityResult)
 *     ca utilizatorul să accepte dialogul de VPN;
 *  2. după RESULT_OK (sau dacă intent-ul era null): `ShieldController.start(ctx)`;
 *  3. starea se citește din `ShieldController.running` (collectAsStateWithLifecycle).
 */
object ShieldController {
    private const val TAG = "VatraShield"

    private val runningState = MutableStateFlow(false)

    /** true cât timp tunelul VPN este stabilit. Îl actualizează doar ShieldVpnService. */
    val running: StateFlow<Boolean> = runningState.asStateFlow()

    /** Intent-ul dialogului de acord pentru VPN, sau null dacă acordul există deja. */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    fun start(context: Context) {
        if (prepareIntent(context) != null) {
            Log.w(TAG, "Scutul nu pornește: lipsește acordul pentru VPN (prepareIntent)")
            return
        }
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
    }

    /** Doar pentru ShieldVpnService. */
    internal fun setRunning(value: Boolean) {
        runningState.value = value
    }
}
