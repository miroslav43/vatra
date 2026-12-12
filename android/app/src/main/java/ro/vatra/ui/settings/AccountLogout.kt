package ro.vatra.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.core.model.KidLogoutRequest
import ro.vatra.core.net.AccountApi
import ro.vatra.core.net.SessionGuard
import ro.vatra.core.net.accountCall
import ro.vatra.shield.onSessionLost
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField

private const val HTTP_FORBIDDEN = 403
private const val PIN_MIN_LENGTH = 4
private const val PIN_MAX_LENGTH = 8

/** Cine iese și ce știe despre contul lui; alege textul de avertizare. */
class LogoutWho(val isMinor: Boolean, val hasAccount: Boolean)

/**
 * „Ieși din cont”: întrebarea, apoi `POST /devices/logout`. La un copil cu zona pornită serverul răspunde 403 și se
 * cere PIN-ul părintelui (`POST /me/kid/logout`). La reușită, telefonul se curăță (jurnal, cereri din coadă, scut,
 * numerele de telefon, sesiunea), iar aplicația duce singură la ecranul de intrare. PIN-ul nu se loghează.
 */
@Composable
fun LogoutFlow(who: LogoutWho, onClose: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askPin by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    if (!askPin) {
        // Dialog propriu, nu ConfirmDialog: acela se închide la „confirm”, iar cererea trebuie să ruleze până la capăt.
        AlertDialog(
            onDismissRequest = { if (!busy) onClose() },
            title = { Text("Ieși din cont?", style = MaterialTheme.typography.titleLarge) },
            text = { Text(logoutWarning(who), style = MaterialTheme.typography.bodyLarge) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            when (val result = leave(context) { logout() }) {
                                is UiResult.Ok -> Unit
                                is UiResult.Error -> {
                                    val needsPin = who.isMinor && result.httpCode == HTTP_FORBIDDEN
                                    if (needsPin) askPin = true else onError(result.message)
                                }
                            }
                            busy = false
                            if (!askPin) onClose()
                        }
                    },
                ) {
                    Text(
                        if (who.hasAccount || who.isMinor) "Ies din cont" else "Ies totuși",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onClose, enabled = !busy) {
                    Text("Renunț", style = MaterialTheme.typography.labelLarge)
                }
            },
        )
        return
    }
    PinDialog(
        error = pinError,
        busy = busy,
        onSubmit = { pin ->
            scope.launch {
                busy = true
                when (val result = leave(context) { kidLogout(KidLogoutRequest(pin)) }) {
                    is UiResult.Ok -> onClose()
                    is UiResult.Error -> pinError = result.message
                }
                busy = false
            }
        },
        onDismiss = { if (!busy) onClose() },
    )
}

/** Cererea de ieșire; dacă merge, curăță telefonul. Cât durează, un 401 întârziat nu se ia drept „scos din familie”. */
private suspend fun <T> leave(
    context: Context,
    call: suspend AccountApi.() -> T,
): UiResult<T> = SessionGuard.whileLeaving {
    val result = accountCall("ieșirea din cont", call)
    if (result is UiResult.Ok) {
        onSessionLost(context)
        SessionGuard.clearNotice()
    }
    result
}

private fun logoutWarning(who: LogoutWho): String = when {
    who.isMinor ->
        "Pe telefonul acesta nu mai rămâne nimic al tău. Dacă zona ta de siguranță e pornită, ai nevoie de PIN-ul " +
            "părintelui. Intri la loc cu „Am cont”."
    who.hasAccount ->
        "Pe telefonul acesta nu mai rămâne nimic al tău: nici jurnalul, nici numerele de telefon salvate. " +
            "Intri la loc cu „Am cont”, cu numele și parola ta."
    else ->
        "Nu ai cont, deci nu te mai poți întoarce în familie: fără un nume de utilizator și o parolă, " +
            "nu mai ai cum să intri. Mai bine fă-ți întâi cont."
}

@Composable
private fun PinDialog(error: String?, busy: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PIN-ul părintelui", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Ca să ieși din cont, scrie PIN-ul pus de părintele tău.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                VatraField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(PIN_MAX_LENGTH) },
                    label = "PIN",
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                )
                error?.let { MessageBox(it, MessageKind.ERROR) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(pin) }, enabled = pin.length >= PIN_MIN_LENGTH && !busy) {
                val style = MaterialTheme.typography.labelLarge
                Text("Ies din cont", style = style, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Renunț", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}
