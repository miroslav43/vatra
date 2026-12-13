package ro.vatra.ui.kids

import android.content.Context
import android.util.Log
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import ro.vatra.ui.theme.pairCodeFromScan

private const val TAG = "VatraPairScan"

/** Ce a ieșit din scanarea codului QR de pe televizor sau din extensie. */
sealed interface ScanResult {
    data class Code(val code: String) : ScanResult
    data class Problem(val message: String) : ScanResult
    data object Cancelled : ScanResult
}

/**
 * Scanerul Google Play: deschide el camera, în ecranul lui, iar aplicația primește doar textul codului. Fără
 * permisiunea camerei și fără ca imaginea să ajungă la Vatra. Prima dată, Google Play poate descărca scanerul.
 */
suspend fun scanPairCode(context: Context): ScanResult {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    val raw = try {
        GmsBarcodeScanning.getClient(context, options).startScan().await().rawValue
    } catch (e: CancellationException) {
        return ScanResult.Cancelled   // omul a închis scanerul
    } catch (e: Exception) {
        Log.w(TAG, "Scanerul nu a pornit (${e.javaClass.simpleName})")
        return ScanResult.Problem("Scanerul nu merge acum pe telefonul acesta. Scrie codul de sub codul QR.")
    }
    return pairCodeFromScan(raw)?.let { ScanResult.Code(it) }
        ?: ScanResult.Problem("Codul scanat nu e un cod Vatra. Scanează codul de pe televizor sau din extensie.")
}
