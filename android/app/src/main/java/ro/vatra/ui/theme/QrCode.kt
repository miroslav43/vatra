package ro.vatra.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import ro.vatra.core.model.PAIR_CODE_LENGTH

/**
 * Codul QR al unui [text] scurt (codul de conectare), negru pe alb, cu marginea liniștită cerută de standard.
 * Se desenează pătrățel cu pătrățel: fără imagini și fără rețea. [description] e ce citește TalkBack.
 */
@Composable
fun QrCode(text: String, size: Dp, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { encode(text) }
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cell = this.size.minDimension / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

private const val QUIET_ZONE = 2

private fun encode(text: String): BitMatrix =
    QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.MARGIN to QUIET_ZONE, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )

/** Codul de conectare din ce a citit scanerul: exact [PAIR_CODE_LENGTH] litere și cifre, altfel null. */
fun pairCodeFromScan(raw: String?): String? {
    val code = raw?.trim()?.uppercase()?.filter { it.isLetterOrDigit() } ?: return null
    return code.takeIf { it.length == PAIR_CODE_LENGTH }
}
