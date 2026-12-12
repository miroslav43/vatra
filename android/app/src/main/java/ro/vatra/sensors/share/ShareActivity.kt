package ro.vatra.sensors.share

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.VatraTheme

/**
 * Primește „Partajează” → Vatra (F2): ACTION_SEND cu text/plain sau orice imagine (`image` + `/` + `*`).
 * STUB din WP-00b; implementarea în WP-D1 (OCR cu ML Kit pe telefon, POST /companion/check,
 * CheckResultScreen). Imaginea nu pleacă niciodată de pe telefon.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VatraTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Verific mesajul… (în lucru, WP-D1)", style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
    }
}
