package ro.vatra.sensors.context

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import ro.vatra.sensors.call.CallListenService

/**
 * Vede apelurile noi (rolul ROLE_CALL_SCREENING, cerut în onboarding). Lasă MEREU apelul să treacă:
 * niciun agent nu blochează apeluri (principiul 8). Răspunde imediat, mult sub limita de 5 s.
 *
 * Fără READ_CONTACTS, sistemul ne trimite doar apelurile de la numere care nu sunt în agendă
 * (android-facts C2), deci un apel primit aici înseamnă „număr necunoscut”: pornim ascultarea.
 * Numărul nu se citește, nu se loghează și nu pleacă de pe telefon.
 */
class VatraCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        try {
            respondToCall(callDetails, allowCall())
        } catch (e: RuntimeException) {
            // Fără răspuns, sistemul lasă oricum apelul să sune după 5 s.
            Log.e(TAG, "respondToCall a eșuat (${e.javaClass.simpleName}); apelul trece oricum")
        }
        if (callDetails.callDirection == Call.Details.DIRECTION_INCOMING) {
            Log.i(TAG, "Apel primit de la un număr care nu e în agendă; pornesc ascultarea")
            CallListenService.startForUnknownCall(applicationContext)
        }
    }

    /** Răspunsul care nu schimbă nimic: nu respinge, nu ascunde, nu oprește soneria, nu sare jurnalul. */
    private fun allowCall(): CallResponse = CallResponse.Builder()
        .setDisallowCall(false)
        .setRejectCall(false)
        .setSilenceCall(false)
        .setSkipCallLog(false)
        .setSkipNotification(false)
        .build()

    private companion object {
        const val TAG = "VatraScreening"
    }
}
