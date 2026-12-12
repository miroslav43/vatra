package ro.vatra.ui.consents

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.vatra.sensors.share.ondevice.OnDeviceSetting
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SwitchRow
import java.io.IOException

private const val TAG = "VatraOnDevice"

/**
 * „Verific mesajele doar pe telefon”: comutatorul pentru [OnDeviceSetting] și explicația sinceră
 * a ce se pierde. Se schimbă doar pe telefon; nu pleacă nimic la server.
 */
@Composable
fun OnDeviceCheckCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember(context) { OnDeviceSetting.flow(context) }
    val enabled by flow.collectAsStateWithLifecycle(initialValue = null)
    var error by remember { mutableStateOf<String?>(null) }
    val current = enabled

    GroupedList {
        SwitchRow(
            title = "Verific mesajele doar pe telefon",
            detail = "Textul nu pleacă de pe telefon. Verificarea e mai simplă: fără AI și fără baza de alerte DNSC.",
            checked = current == true,
            enabled = current != null,
            onChange = { value ->
                scope.launch {
                    error = try {
                        OnDeviceSetting.set(context, value)
                        null
                    } catch (e: IOException) {
                        Log.e(TAG, "Setarea de verificare nu poate fi salvată (${e.javaClass.simpleName})")
                        "Nu am putut salva alegerea. Încearcă din nou."
                    }
                }
            },
        )
    }
    error?.let { MessageBox(it, MessageKind.ERROR) }
}
