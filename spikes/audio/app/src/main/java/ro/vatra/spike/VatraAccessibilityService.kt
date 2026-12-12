package ro.vatra.spike

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Calea (b): înregistrare direct din serviciul de accesibilitate.
 * Excepția Android pentru sunetul din timpul apelului privește aplicațiile cu serviciu de accesibilitate legat.
 * Serviciul nu citește conținutul ferestrelor; evenimentele primite sunt ignorate.
 */
class VatraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = WeakReference(this)
        SpikeLog.event("accesibilitate: serviciu CONECTAT")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intenționat gol: spike-ul nu folosește conținutul ecranului.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect("onUnbind")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect("onDestroy")
        super.onDestroy()
    }

    /** Comanda din UI: pornește AudioRecord din contextul acestui serviciu. */
    fun startRecording(source: AudioSourceOption): Boolean {
        SpikeLog.event("accesibilitate: comandă de pornire pentru ${source.name}")
        return Recorders.start(this, RecordingHost.ACCESSIBILITY, source)
    }

    fun stopRecording() {
        Recorders.stopHost(RecordingHost.ACCESSIBILITY)
    }

    private fun disconnect(reason: String) {
        if (current?.get() !== this) return
        Recorders.stopHost(RecordingHost.ACCESSIBILITY)
        current = null
        SpikeLog.event("accesibilitate: serviciu deconectat ($reason)")
    }

    companion object {
        @Volatile
        private var current: WeakReference<VatraAccessibilityService>? = null

        val instance: VatraAccessibilityService? get() = current?.get()
    }
}
