package ro.vatra.spike

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection

/**
 * Întrebarea 2: este legat serviciul pentru un apel de la un număr care nu e în agendă?
 * Se loghează ora, direcția și dacă numărul e prezent; din număr doar ultimele 2 cifre.
 * Răspunsul lasă MEREU apelul să treacă (CallResponse implicit: nu blochează, nu respinge, nu ascunde).
 */
class VatraCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        try {
            SpikeLog.event(describe(callDetails))
        } catch (e: Exception) {
            SpikeLog.error("onScreenCall: nu am putut citi detaliile apelului", e)
        } finally {
            respondToCall(callDetails, CallResponse.Builder().build())
        }
    }

    private fun describe(details: Call.Details): String {
        val digits = details.handle?.schemeSpecificPart.orEmpty().filter(Char::isDigit)
        val present = digits.isNotEmpty()
        val tail = if (digits.length >= 2) "…${digits.takeLast(2)}" else "—"
        val delayMs = System.currentTimeMillis() - details.creationTimeMillis
        return "onScreenCall: apel ${direction(details)}, număr prezent=${if (present) "da" else "nu"}, " +
            "ultimele cifre=$tail, prezentare=${presentation(details)}, verificare=${verification(details)}, " +
            "la ${delayMs} ms de la crearea apelului, mod audio=${AudioModeWatcher.currentModeName()}; " +
            "răspuns: apelul trece"
    }

    private fun direction(details: Call.Details): String = when (details.callDirection) {
        Call.Details.DIRECTION_INCOMING -> "de intrare"
        Call.Details.DIRECTION_OUTGOING -> "de ieșire"
        else -> "cu direcție necunoscută"
    }

    private fun presentation(details: Call.Details): String = when (details.handlePresentation) {
        android.telecom.TelecomManager.PRESENTATION_ALLOWED -> "permis"
        android.telecom.TelecomManager.PRESENTATION_RESTRICTED -> "ascuns"
        android.telecom.TelecomManager.PRESENTATION_UNKNOWN -> "necunoscut"
        android.telecom.TelecomManager.PRESENTATION_PAYPHONE -> "telefon public"
        else -> "altul (${details.handlePresentation})"
    }

    private fun verification(details: Call.Details): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "n/a (sub Android 11)"
        return when (details.callerNumberVerificationStatus) {
            Connection.VERIFICATION_STATUS_PASSED -> "trecută"
            Connection.VERIFICATION_STATUS_FAILED -> "eșuată"
            else -> "neverificat"
        }
    }
}
