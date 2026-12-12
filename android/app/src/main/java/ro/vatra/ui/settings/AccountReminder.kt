package ro.vatra.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ro.vatra.core.Session
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors

/**
 * Omul din familie care încă nu are cont (a intrat cu un cod, înainte de conturi) nu e dat afară: primește acest card,
 * în Setări și pe ecranul de start al adultului și al bunicii, până își face cont. true doar dacă serverul a spus
 * sigur că nu are (un server vechi, fără conturi, sau fără rețea → fără card). Copilul nu-l vede: contul lui îl pune tutorele.
 */
@Composable
fun rememberNeedsAccount(): Boolean {
    var needs by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val member = Session.member() ?: return@LaunchedEffect
        if (member.isMinor) return@LaunchedEffect
        val result = accountCall("contul meu") { account() }
        needs = result is UiResult.Ok && result.value.username == null && !result.value.managedByGuardian
    }
    return needs
}

/** „Fă-ți cont, ca să nu pierzi accesul”: duce la „Contul meu”. */
@Composable
fun AccountReminderCard(onOpen: () -> Unit) {
    InfoCard(color = VatraColors.EmberContainer) {
        SectionTitle("Fă-ți cont, ca să nu pierzi accesul")
        SecondaryText(
            "Dacă îți schimbi sau îți pierzi telefonul, fără cont nu mai poți intra în familie. " +
                "Îți ia un minut: un nume de utilizator și o parolă.",
        )
        SecondaryButton(text = "Fă-mi cont", onClick = onOpen)
    }
}
