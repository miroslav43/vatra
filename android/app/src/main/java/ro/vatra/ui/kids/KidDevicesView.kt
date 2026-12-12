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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidDeviceOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PAIR_CODE_LENGTH
import ro.vatra.core.model.PairClaimRequest
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

/**
 * Televizorul și browserul copilului: conectarea cu codul de pe ecranul lor și deconectarea. Dispozitivul apare
 * în listă după ce întreabă el serverul (la 3 s), de aceea ecranul se recitește mai des cât e deschis.
 */
@Composable
fun KidDevicesView(kid: KidOut, reload: suspend () -> Unit, onBack: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var toRemove by remember { mutableStateOf<KidDeviceOut?>(null) }
    val actions = rememberKidActions(reload)

    toRemove?.let { device ->
        ConfirmDialog(
            title = "Deconectezi „${device.label}”?",
            text = "Dispozitivul nu mai primește regulile copilului. Îl poți conecta din nou cu un cod.",
            confirm = "Deconectează",
            onConfirm = {
                actions.run("Am deconectat dispozitivul.", {
                    kidCall("deconectarea") { disconnectDevice(kid.id, device.id) }
                })
            },
            onDismiss = { toRemove = null },
            destructive = true,
        )
    }

    VatraScreen(title = "Televizor și browser", onBack = onBack) {
        ActionMessages(actions)
        InfoCard {
            Text("Conectează cu un cod", style = MaterialTheme.typography.titleLarge)
            SecondaryText(
                "Deschide Vatra pe televizor sau extensia Vatra în browser. Scrie aici codul de $PAIR_CODE_LENGTH " +
                    "caractere de pe ecran. Codul ține 10 minute.",
            )
            VatraField(
                value = code,
                onValueChange = { typed ->
                    code = typed.uppercase().filter { it.isLetterOrDigit() }.take(PAIR_CODE_LENGTH)
                },
                label = "Codul",
                large = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password, // fără sugestii; codul nu intră în dicționarul tastaturii
                ),
            )
            BigButton(
                text = if (actions.busy) "Se conectează…" else "Conectează",
                enabled = code.length == PAIR_CODE_LENGTH && !actions.busy,
                onClick = {
                    val typed = code
                    actions.run(
                        "Codul e bun. Dispozitivul apare aici în câteva secunde.",
                        { kidCall("conectarea") { connectDevice(kid.id, PairClaimRequest(typed)) } },
                    ) { code = "" }
                },
            )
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

@Composable
private fun DeviceRow(device: KidDeviceOut, enabled: Boolean, onDisconnect: () -> Unit) {
    val works = KidTexts.deviceProblem(device) == null
    ListRow(
        title = device.label,
        detail = KidTexts.deviceStatus(device),
        detailColor = if (works) Color.Unspecified else MaterialTheme.colorScheme.error,
        leading = { IconTile(deviceIcon(device.kind), if (works) Color.Unspecified else VatraColors.Danger) },
        // Telefonul copilului ține de familie, nu doar de zona copilului: nu se deconectează de aici.
        trailing = if (device.kind == KidDeviceKind.PHONE) null else ({
            TextButton(onClick = onDisconnect, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Scoate", style = MaterialTheme.typography.labelMedium)
            }
        }),
    )
}

@DrawableRes
private fun deviceIcon(kind: KidDeviceKind): Int = when (kind) {
    KidDeviceKind.TV -> R.drawable.ic_tv
    KidDeviceKind.BROWSER -> R.drawable.ic_computer
    KidDeviceKind.PHONE -> R.drawable.ic_shield
}
