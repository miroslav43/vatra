package ro.vatra.ui.theme

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.sensors.share.RomanianNames

/*
 * Apelurile se fac doar cu ACTION_DIAL: se deschide formarea numărului, omul apasă singur „Sună”.
 * Aplicația nu are CALL_PHONE. Numerele stau doar în Session (DataStore), pe telefon.
 */

private const val TAG = "VatraPhone"

/** Numărul de urgență afișat pe ecranul „Ajutor acum”. */
const val EMERGENCY_NUMBER = "112"

/**
 * Deschide formarea numărului. @return false dacă telefonul nu are o aplicație de apel.
 * Nu logăm numărul.
 */
fun openDialer(context: Context, phone: String): Boolean {
    val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nu există aplicație de apel (${e.javaClass.simpleName})")
        false
    }
}

const val NO_DIALER_MESSAGE = "Telefonul nu poate deschide formarea numărului."

/**
 * Dialog care cere numărul de telefon al unei persoane și îl salvează local (Session.setPhone).
 * @param onSaved primește numărul salvat (de exemplu, pentru apelul care a cerut dialogul).
 */
@Composable
fun PhoneDialog(
    personName: String,
    memberId: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Numărul ${RomanianNames.genitive(personName)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap)) {
                Text(
                    "Numărul rămâne doar pe acest telefon. Nu îl trimitem nicăieri.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PhoneField(value = value, onValueChange = { value = it; error = null }, label = "Număr de telefon")
                error?.let { MessageBox(it, MessageKind.ERROR) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    error = savePhone(memberId, value)
                    if (error == null) onSaved(value.trim())
                }
            }) { Text("Salvează") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț") } },
    )
}

@Composable
fun PhoneField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = modifier.fillMaxWidth(),
    )
}

/** @return null dacă numărul s-a salvat, altfel mesajul de eroare pentru om. */
suspend fun savePhone(memberId: String, phone: String): String? {
    if (phone.isBlank()) return "Scrie numărul de telefon."
    return try {
        Session.setPhone(memberId, phone)
        null
    } catch (e: IllegalArgumentException) {
        "Numărul nu pare corect. Scrie-l doar cu cifre, de exemplu 0722 123 456."
    }
}
