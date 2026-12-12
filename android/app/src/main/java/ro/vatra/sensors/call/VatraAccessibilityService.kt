package ro.vatra.sensors.call

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Serviciul de accesibilitate (F1), pornit de bunică din Setări → Accesibilitate. Face trei lucruri:
 * 1. arată avertizarea peste ecranul de apel ([WarningOverlay], TYPE_ACCESSIBILITY_OVERLAY);
 * 2. din evenimentele TYPE_WINDOW_STATE_CHANGED vede doar ce aplicație e în prim-plan: dacă e o aplicație
 *    bancară din [BankingApps] în timpul unui apel, CallListenService trimite `app_foreground` (fără nume);
 * 3. prin simpla lui existență, permite aplicației să primească sunet în timpul apelului (android-facts C1).
 *
 * Nu citește conținutul ferestrelor (canRetrieveWindowContent=false) și nu apasă nimic în locul omului.
 */
class VatraAccessibilityService : AccessibilityService() {

    private var overlay: WarningOverlay? = null
    private var lastWasBanking = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = WarningOverlay(this)
        current = WeakReference(this)
        Log.i(TAG, "Serviciul de accesibilitate e conectat")
        // O avertizare deja afișată ca notificare trece peste ecranul de apel.
        CallAlerts.current.value?.let { showAlert(it) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg in IGNORED_PACKAGES) return
        val banking = BankingApps.isBanking(pkg)
        if (banking && !lastWasBanking) CallListenService.reportBankingAppForeground()
        lastWasBanking = banking
    }

    override fun onInterrupt() {
        // Nimic de întrerupt: serviciul nu oferă feedback vocal.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        overlay?.hide()
        overlay = null
        if (current?.get() === this) current = null
        Log.i(TAG, "Serviciul de accesibilitate s-a deconectat")
    }

    companion object {
        private const val TAG = "VatraA11y"

        /** Ferestre de sistem care vin peste orice aplicație și nu schimbă aplicația din prim-plan. */
        private val IGNORED_PACKAGES = setOf("com.android.systemui", "android")

        @Volatile
        private var current: WeakReference<VatraAccessibilityService>? = null

        /** Adevărat cât serviciul e pornit din setări și conectat. */
        val isConnected: Boolean get() = current?.get() != null

        /** Firul principal. @return false dacă serviciul nu e conectat sau fereastra nu a putut fi adăugată. */
        fun showAlert(alert: CallAlert): Boolean {
            val service = current?.get() ?: return false
            val view = service.overlay ?: return false
            return view.show(
                alert = alert,
                onPrimary = { CallAlerts.perform(service, alert) },
                onSkip = { CallAlerts.dismiss(service) },
                onCorrect = { CallAlerts.correct(service) },
            )
        }

        /** Firul principal. */
        fun hideAlert() {
            current?.get()?.overlay?.hide()
        }
    }
}
