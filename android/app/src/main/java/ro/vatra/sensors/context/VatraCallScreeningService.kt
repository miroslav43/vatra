package ro.vatra.sensors.context

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Vede apelurile primite (rolul de call screening, cerut în onboarding). Lasă MEREU apelul să treacă:
 * niciun agent nu blochează apeluri. STUB din WP-00b; în WP-D2 pornește ascultarea pentru un număr
 * necunoscut (CallListenService.start). De verificat pe telefonul de demo.
 */
class VatraCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        // Răspunsul implicit al builder-ului: nu respinge, nu ascunde, nu oprește soneria.
        respondToCall(callDetails, CallResponse.Builder().build())
        // TODO(WP-D2): număr necunoscut (callDetails.callerNumberVerificationStatus / direcția) → ascultare.
    }
}
