package ro.vatra.ui.kids

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidSettingsUpdate
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraField

/*
 * PIN-ul tutorelui, între 4 și 8 cifre, scris de două ori. Stă doar în `remember`: nu ajunge în rememberSaveable,
 * în log sau pe disc.
 */

internal val PIN_LENGTH = 4..8

internal object KidPinTexts {

    const val WHAT_FOR =
        "Cu PIN-ul pornești „Pauză pentru adulți” pe televizor și în browser: două ore fără reguli și fără istoric. " +
            "Tot cu el se iese din contul copilului, de pe telefonul lui."

    const val LATER = "Nu acum: îl poți pune oricând din „Setări și tutori”."

    const val MISMATCH = "Cele două PIN-uri nu sunt la fel."

    fun removeWarning(name: String): String =
        "Fără PIN nu mai poți porni „Pauză pentru adulți”, iar $name nu mai poate ieși din cont de pe telefonul lui: " +
            "îl scoți doar tu, din „Televizor și browser”. Poți pune alt PIN oricând."
}

/** PIN-ul e bun de trimis: lungime potrivită și scris la fel de două ori. */
internal fun pinsMatch(pin: String, again: String): Boolean = pin.length in PIN_LENGTH && pin == again

/** Cele două câmpuri, doar cu cifre; mesajul de nepotrivire apare când cele două au aceeași lungime. */
@Composable
internal fun KidPinFields(
    pin: String,
    onPin: (String) -> Unit,
    again: String,
    onAgain: (String) -> Unit,
    enabled: Boolean,
) {
    val digits = { typed: String -> typed.filter { it in '0'..'9' }.take(PIN_LENGTH.last) }
    VatraField(
        value = pin,
        onValueChange = { onPin(digits(it)) },
        label = "PIN-ul, între ${PIN_LENGTH.first} și ${PIN_LENGTH.last} cifre",
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
    VatraField(
        value = again,
        onValueChange = { onAgain(digits(it)) },
        label = "PIN-ul, încă o dată",
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
    if (pin.length in PIN_LENGTH && again.length >= pin.length && pin != again) {
        MessageBox(KidPinTexts.MISMATCH, MessageKind.ERROR)
    }
}

/** „PIN pentru adulți” din setările copilului: se pune sau se schimbă (scris de două ori) și se poate scoate. */
@Composable
internal fun PinSection(kid: KidOut, busy: Boolean, save: (String, KidSettingsUpdate) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }

    if (confirmRemove) {
        ConfirmDialog(
            title = "Scoți PIN-ul?",
            text = KidPinTexts.removeWarning(kid.displayName),
            confirm = "Scoate PIN-ul",
            onConfirm = { save("Am scos PIN-ul.", KidSettingsUpdate(clearPin = true)) },
            onDismiss = { confirmRemove = false },
            destructive = true,
        )
    }
    SectionTitle("PIN pentru adulți")
    InfoCard {
        Text(
            KidPinTexts.WHAT_FOR + if (kid.hasPin) " Ai deja un PIN; aici îl schimbi." else " Încă nu ai ales un PIN.",
            style = MaterialTheme.typography.bodyLarge,
        )
        KidPinFields(pin, { pin = it }, again, { again = it }, enabled = !busy)
        SecondaryButton("Salvează PIN-ul", enabled = !busy && pinsMatch(pin, again), onClick = {
            save("Am salvat PIN-ul.", KidSettingsUpdate(pin = pin))
            pin = ""
            again = ""
        })
        if (kid.hasPin) SmallLink("Scoate PIN-ul", onClick = { if (!busy) confirmRemove = true })
    }
}
