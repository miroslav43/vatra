package ro.vatra.ui.kids

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ro.vatra.core.model.PASSWORD_MAX_LENGTH
import ro.vatra.core.model.PASSWORD_MIN_LENGTH
import ro.vatra.core.model.USERNAME_MAX_LENGTH
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.VatraField

/*
 * Câmpurile contului unui copil, aceleași la „Adaugă copil” și în ecranul lui. Numele de utilizator și parola se țin
 * doar cu `remember`: nu ajung în rememberSaveable, în log sau pe disc.
 */

internal object KidAccountTexts {

    const val USERNAME_RULES =
        "Numele de utilizator are litere mici fără diacritice, cifre, punct sau liniuță. Nu pune numele lui întreg " +
            "și nici anul nașterii: oricine le-ar ghici."

    const val PASSWORD_RULES =
        "Parola are cel puțin $PASSWORD_MIN_LENGTH caractere. O poți schimba oricând din ecranul copilului."

    const val MISMATCH = "Cele două parole nu sunt la fel."

    const val CHANGES_DEVICES = "Deconectează dispozitivele lui acum"

    fun changesDevicesDetail(name: String): String =
        "Telefonul, televizorul și browserul ${RomanianNames.genitive(name)} cer din nou numele și parola. " +
            "Altfel rămân conectate."

    fun installSteps(name: String): List<String> = listOf(
        "Instalează Vatra pe telefonul ${RomanianNames.genitive(name)}.",
        "La început, apasă „Am cont”.",
        "Scrie numele de utilizator și parola pe care le-ai ales.",
        "Copilul citește ce vezi tu și apasă „Am înțeles”. Abia atunci pornește zona.",
    )
}

/** Un nume de utilizator curat: litere mici fără diacritice, cifre, punct, liniuță, liniuță jos. */
internal fun cleanUsername(typed: String): String =
    typed.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }
        .take(USERNAME_MAX_LENGTH)

/** Parola e bună de trimis: lungă destul și scrisă la fel de două ori. */
internal fun passwordsMatch(password: String, again: String): Boolean =
    password.length in PASSWORD_MIN_LENGTH..PASSWORD_MAX_LENGTH && password == again

/** Numele (doar când [askUsername]), parola și parola încă o dată, cu regulile dedesubt. */
@Composable
internal fun KidAccountFields(
    username: String,
    onUsername: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    again: String,
    onAgain: (String) -> Unit,
    askUsername: Boolean,
    enabled: Boolean,
) {
    if (askUsername) {
        VatraField(
            value = username,
            onValueChange = { onUsername(cleanUsername(it)) },
            label = "Numele de utilizator",
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
            ),
        )
        SectionNote(KidAccountTexts.USERNAME_RULES)
    }
    VatraField(
        value = password,
        onValueChange = { onPassword(it.take(PASSWORD_MAX_LENGTH)) },
        label = if (askUsername) "Parola" else "Parola nouă",
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
    VatraField(
        value = again,
        onValueChange = { onAgain(it.take(PASSWORD_MAX_LENGTH)) },
        label = "Parola, încă o dată",
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
    SectionNote(KidAccountTexts.PASSWORD_RULES)
}
