package ro.vatra.ui.kids

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidDeviceOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PAIR_CODE_LENGTH
import ro.vatra.core.model.PairClaimRequest
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraColors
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
        )
    }

    VatraScreen(title = "Televizor și browser", onBack = onBack) {
        ActionMessages(actions)
        InfoCard {
            Text("Conectează cu un cod", style = MaterialTheme.typography.titleLarge)
            Text(
                "Deschide Vatra pe televizor sau extensia Vatra în browser. Scrie aici codul de $PAIR_CODE_LENGTH " +
                    "caractere de pe ecran. Codul ține 10 minute.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = code,
                onValueChange = { typed ->
                    code = typed.uppercase().filter { it.isLetterOrDigit() }.take(PAIR_CODE_LENGTH)
                },
                label = { Text("Codul") },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password, // fără sugestii; codul nu intră în dicționarul tastaturii
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            BigButton(
                text = if (actions.busy) "Se conectează…" else "Conectează",
                enabled = code.length == PAIR_CODE_LENGTH && !actions.busy,
                color = VatraColors.Calm,
                onClick = {
                    val typed = code
                    actions.run(
                        "Codul e bun. Dispozitivul apare aici în câteva secunde.",
                        { kidCall("conectarea") { connectDevice(kid.id, PairClaimRequest(typed)) } },
                    ) { code = "" }
                },
            )
        }
        if (kid.devices.isEmpty()) {
            Text("Niciun dispozitiv conectat încă.", style = MaterialTheme.typography.bodyLarge)
        }
        kid.devices.forEach { device ->
            InfoCard {
                Text(device.label, style = MaterialTheme.typography.titleMedium)
                Text(KidTexts.deviceKind(device.kind), style = MaterialTheme.typography.bodyMedium)
                Text(
                    KidTexts.deviceStatus(device),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (KidTexts.deviceProblem(device) == null) VatraColors.Ink else VatraColors.Danger,
                )
                // Telefonul copilului ține de familie, nu doar de zona copilului: nu se deconectează de aici.
                if (device.kind != KidDeviceKind.PHONE) {
                    SecondaryButton("Deconectează", enabled = !actions.busy, onClick = { toRemove = device })
                }
            }
        }
    }
}
