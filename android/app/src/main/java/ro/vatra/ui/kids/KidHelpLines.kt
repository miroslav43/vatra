package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.ui.theme.EMERGENCY_NUMBER
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.openDialer

/*
 * Pe telefonul copilului, când n-are încă oameni de sprijin: „Ajutor acum” n-are pe cine anunța, deci îi arătăm
 * numerele la care poate suna singur și îl îndemnăm să-și aleagă oameni de sprijin. Apelul se face doar cu
 * ACTION_DIAL: omul apasă singur „Sună”.
 */

private const val CHILD_PHONE_NUMBER = "116111"
private const val CHILD_PHONE_SHOWN = "116 111"
private const val RECHECK_MS = 5_000L

internal object KidHelpTexts {
    const val TITLE = "Încă nu ai oameni de sprijin"
    const val DETAIL =
        "„Ajutor acum” nu ajunge la nimeni din familie. Dacă ai nevoie de ajutor, poți suna chiar tu, gratuit:"
    const val CHOOSE = "Alege-ți oameni de sprijin din familie: Setări, apoi „Oamenii mei de sprijin”."
}

/** Adevărat cât omul de pe telefon n-are niciun om de sprijin ales (după ce familia s-a încărcat). */
@Composable
fun rememberHasNoHelpers(): Boolean {
    var none by remember { mutableStateOf(false) }
    PollWhileVisible(key = Unit, intervalMs = RECHECK_MS) { none = Session.helpers().isEmpty() }
    return none
}

/** 116 111 (Telefonul Copilului) și 112, cu apelare prin ACTION_DIAL, și îndemnul să-și aleagă oameni de sprijin. */
@Composable
fun NoHelpersCard(onChooseHelpers: (() -> Unit)? = null) {
    val context = LocalContext.current
    var noDialer by remember { mutableStateOf(false) }
    InfoCard(color = VatraColors.EmberContainer) {
        Text(KidHelpTexts.TITLE, style = MaterialTheme.typography.titleMedium)
        SecondaryText(KidHelpTexts.DETAIL)
        SecondaryButton(
            text = "Telefonul Copilului: $CHILD_PHONE_SHOWN",
            icon = R.drawable.ic_call,
            onClick = { noDialer = !openDialer(context, CHILD_PHONE_NUMBER) },
        )
        SecondaryButton(
            text = "Urgențe: $EMERGENCY_NUMBER",
            icon = R.drawable.ic_call,
            onClick = { noDialer = !openDialer(context, EMERGENCY_NUMBER) },
        )
        if (noDialer) MessageBox(NO_DIALER_MESSAGE, MessageKind.ERROR)
        SecondaryText(KidHelpTexts.CHOOSE)
        if (onChooseHelpers != null) SecondaryButton("Aleg oameni de sprijin", onClick = onChooseHelpers)
    }
}
