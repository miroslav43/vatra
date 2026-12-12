package ro.vatra.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.model.LoginKind
import ro.vatra.core.model.MyDeviceOut
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.formatLocalTime

/** „Unde sunt conectat” (`GET /me/devices`): telefoanele, televizoarele și browserele în care e contul meu. */
@Composable
fun DevicesStep(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<MyDeviceOut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var askFor by remember { mutableStateOf<MyDeviceOut?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = accountCall("dispozitivele mele") { myDevices() }) {
            is UiResult.Ok -> {
                devices = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LaunchedEffect(Unit) { reload() }

    DevicesContent(devices = devices, error = error, onDisconnect = { askFor = it }, onBack = onBack)
    askFor?.let { device ->
        ConfirmDialog(
            title = "Deconectezi ${device.label}?",
            text = "Dispozitivul acesta nu va mai intra în contul tău până nu scrie din nou numele și parola.",
            confirm = "Deconectează",
            destructive = true,
            onDismiss = { askFor = null },
            onConfirm = {
                scope.launch {
                    when (val result = accountCall("deconectarea") { disconnectMyDevice(device.id) }) {
                        is UiResult.Ok -> reload()
                        is UiResult.Error -> error = result.message
                    }
                }
            },
        )
    }
}

@Composable
fun DevicesContent(
    devices: List<MyDeviceOut>?,
    error: String?,
    onDisconnect: (MyDeviceOut) -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Unde sunt conectat", onBack = onBack) {
        Text(
            "Aici sunt dispozitivele în care e contul tău. Dacă ai pierdut sau ai vândut un telefon, deconectează-l.",
            style = MaterialTheme.typography.bodyLarge,
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        when {
            devices == null -> if (error == null) LoadingBlock()
            devices.isEmpty() -> EmptyState(R.drawable.ic_lock, "Nu am găsit niciun dispozitiv")
            else -> GroupedList {
                devices.forEachIndexed { index, device ->
                    if (index > 0) RowDivider(inset = false)
                    ListRow(
                        title = device.label,
                        detail = deviceDetail(device),
                        trailing = if (device.current) null else ({ DisconnectButton(device, onDisconnect) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun DisconnectButton(device: MyDeviceOut, onDisconnect: (MyDeviceOut) -> Unit) {
    TextButton(onClick = { onDisconnect(device) }) {
        Text("Deconectează", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
    }
}

private fun deviceDetail(device: MyDeviceOut): String {
    val kind = when (device.kind) {
        LoginKind.PHONE -> "Telefon"
        LoginKind.TV -> "Televizor"
        LoginKind.BROWSER -> "Browser"
        LoginKind.WEB -> "Pagina web"
    }
    if (device.current) return "$kind · telefonul acesta"
    val seen = device.lastSeenAt?.let { "folosit ${formatLocalTime(it)}" } ?: "încă nefolosit"
    return "$kind · $seen"
}
