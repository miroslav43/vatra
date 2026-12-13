package ro.vatra.ui.kids

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidDeviceOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PAIR_CODE_LENGTH
import ro.vatra.core.model.PairClaimRequest
import ro.vatra.core.model.PairPreview
import ro.vatra.core.net.accountCall
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

/**
 * Dispozitivele copilului: conectarea cu codul de pe ecranul lor, întâi cu „Chrome pe Windows” arătat spre
 * confirmare, și scoaterea lor, telefonul tot. Dispozitivul apare în listă după ce întreabă el serverul (la 3 s), de
 * aceea ecranul se recitește mai des cât e deschis.
 */
@Composable
fun KidDevicesView(kid: KidOut, reload: suspend () -> Unit, onBack: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var toRemove by remember { mutableStateOf<KidDeviceOut?>(null) }
    var preview by remember { mutableStateOf<PairPreview?>(null) }
    var scanProblem by remember { mutableStateOf<String?>(null) }
    val actions = rememberKidActions(reload)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Întâi serverul spune ce dispozitiv a deschis codul; abia după „Conectează” se leagă.
    val check: (String) -> Unit = { typed ->
        actions.run(
            success = null,
            action = { accountCall("verificarea codului") { previewDevice(kid.id, PairClaimRequest(typed)) } },
            onOk = { preview = it },
        )
    }
    val scan: () -> Unit = {
        scanProblem = null
        scope.launch {
            when (val result = scanPairCode(context)) {
                is ScanResult.Code -> {
                    code = result.code
                    check(result.code)
                }
                is ScanResult.Problem -> scanProblem = result.message
                ScanResult.Cancelled -> Unit
            }
        }
    }

    toRemove?.let { device ->
        ConfirmDialog(
            title = if (device.kind == KidDeviceKind.PHONE) {
                "Scoți telefonul din cont?"
            } else {
                "Deconectezi „${device.label}”?"
            },
            text = KidDevicesTexts.removeText(kid, device),
            confirm = if (device.kind == KidDeviceKind.PHONE) "Scoate telefonul" else "Deconectează",
            onConfirm = {
                actions.run("Am deconectat dispozitivul.", {
                    kidCall("deconectarea") { disconnectDevice(kid.id, device.id) }
                })
            },
            onDismiss = { toRemove = null },
            destructive = true,
        )
    }
    preview?.let { found ->
        val typed = code
        ConfirmDialog(
            title = KidDevicesTexts.connectTitle(kid.displayName, found),
            text = KidDevicesTexts.CONNECT_TEXT,
            confirm = "Conectează",
            onConfirm = {
                actions.run(
                    "Codul e bun. Dispozitivul apare aici în câteva secunde.",
                    { kidCall("conectarea") { connectDevice(kid.id, PairClaimRequest(typed)) } },
                ) { code = "" }
            },
            onDismiss = { preview = null },
        )
    }

    VatraScreen(title = "Dispozitivele ${RomanianNames.genitive(kid.displayName)}", onBack = onBack) {
        ActionMessages(actions)
        ConnectCard(code, onCode = { code = it }, busy = actions.busy, problem = scanProblem, onScan = scan) {
            check(code)
        }
        SectionTitle("Conectate")
        if (kid.devices.isEmpty()) {
            SectionNote("Niciun dispozitiv conectat încă.")
            return@VatraScreen
        }
        GroupedList {
            kid.devices.forEachIndexed { index, device ->
                if (index > 0) RowDivider()
                DeviceRow(device, enabled = !actions.busy, onDisconnect = { toRemove = device })
            }
        }
    }
}

internal object KidDevicesTexts {

    /** Ce se întâmplă cu dispozitivul scos; telefonul iese din cont și poate intra la loc cu numele și parola. */
    fun removeText(kid: KidOut, device: KidDeviceOut): String {
        val whose = RomanianNames.genitive(kid.displayName)
        return when {
            device.kind != KidDeviceKind.PHONE ->
                "Dispozitivul nu mai primește regulile copilului. Îl poți conecta din nou cu un cod."
            kid.accountUsername != null ->
                "Telefonul iese din contul $whose și nu mai primește regulile. Poate intra din nou cu numele de " +
                    "utilizator și parola lui."
            else ->
                "Telefonul iese din contul $whose și nu mai primește regulile. Ca să intre din nou, are nevoie de " +
                    "un cont: îl faci din ecranul lui."
        }
    }

    /** „Conectezi „Chrome pe Windows” la contul lui Andrei?”: omul vede ce dispozitiv a deschis codul. */
    fun connectTitle(name: String, found: PairPreview): String =
        "Conectezi „${found.label}” la contul ${RomanianNames.genitive(name)}?"

    const val CONNECT_TEXT =
        "Dispozitivul primește regulile zonei și apare la „Conectate”. Dacă nu tu ai deschis codul pe el, " +
            "apasă „Renunț”."
}

/** „Scanează codul QR” sau câmpul codului și „Conectează”; amândouă arată întâi ce dispozitiv e. */
@Composable
private fun ConnectCard(
    code: String,
    onCode: (String) -> Unit,
    busy: Boolean,
    problem: String?,
    onScan: () -> Unit,
    onConnect: () -> Unit,
) {
    InfoCard {
        Text("Conectează cu un cod", style = MaterialTheme.typography.titleLarge)
        SecondaryText(
            "Deschide Vatra pe televizor sau extensia Vatra în browser și scanează codul QR de pe ecran. Sau scrie " +
                "codul de $PAIR_CODE_LENGTH caractere de sub el. Codul ține 10 minute.",
        )
        BigButton(text = "Scanează codul QR", enabled = !busy, onClick = onScan)
        problem?.let { MessageBox(it, MessageKind.ERROR) }
        VatraField(
            value = code,
            onValueChange = { typed ->
                onCode(typed.uppercase().filter { it.isLetterOrDigit() }.take(PAIR_CODE_LENGTH))
            },
            label = "Codul",
            large = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password, // fără sugestii; codul nu intră în dicționarul tastaturii
            ),
        )
        SecondaryButton(
            text = if (busy) "Se verifică…" else "Conectează",
            enabled = code.length == PAIR_CODE_LENGTH && !busy,
            onClick = onConnect,
        )
    }
}

@Composable
private fun DeviceRow(device: KidDeviceOut, enabled: Boolean, onDisconnect: () -> Unit) {
    val works = KidTexts.deviceProblem(device) == null
    ListRow(
        title = device.label,
        detail = KidTexts.deviceStatus(device),
        detailColor = if (works) Color.Unspecified else MaterialTheme.colorScheme.error,
        leading = { IconTile(deviceIcon(device.kind), if (works) Color.Unspecified else VatraColors.Danger) },
        trailing = {
            TextButton(onClick = onDisconnect, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Scoate", style = MaterialTheme.typography.labelMedium)
            }
        },
    )
}

@DrawableRes
private fun deviceIcon(kind: KidDeviceKind): Int = when (kind) {
    KidDeviceKind.TV -> R.drawable.ic_tv
    KidDeviceKind.BROWSER -> R.drawable.ic_computer
    KidDeviceKind.PHONE -> R.drawable.ic_shield
}
