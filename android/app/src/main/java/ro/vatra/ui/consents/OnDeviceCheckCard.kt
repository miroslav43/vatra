package ro.vatra.ui.consents

import android.util.Log
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.vatra.sensors.share.ondevice.OnDeviceSetting
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.VatraDimens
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

    InfoCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VatraDimens.ButtonHeight)
                .toggleable(
                    value = current == true,
                    enabled = current != null,
                    role = Role.Switch,
                    onValueChange = { value ->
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
                ),
        ) {
            Text(
                "Verific mesajele doar pe telefon",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = current == true, onCheckedChange = null, enabled = current != null)
        }
        Text(
            "Textul nu pleacă de pe telefon. Verificarea e mai simplă: fără AI și fără baza de alerte DNSC.",
            style = MaterialTheme.typography.bodyMedium,
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
    }
}
