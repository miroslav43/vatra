package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ro.vatra.core.KidNotice
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.VatraScreen

/**
 * „Ce i se spune copilului”: textul pe care îl citește copilul înainte să pornească zona, ca tutorele să știe ce a
 * citit. E [KidNotice.sections] pentru treapta lui, folosit ca atare; fără rețea.
 */
@Composable
fun KidNoticeView(kid: KidOut, onBack: () -> Unit) {
    VatraScreen(title = "Ce i se spune copilului", onBack = onBack) {
        SecondaryText(
            "Asta citește ${kid.displayName} pe ecranul lui, la treapta ${kid.tier}, înainte să pornească zona. " +
                "Textul e același pe telefon, pe televizor și în browser.",
        )
        if (kid.noticeSeen) {
            MessageBox("A citit textul și a apăsat „Am înțeles”.", MessageKind.SUCCESS)
        } else {
            MessageBox(NOTICE_WAITING, MessageKind.INFO)
        }
        KidNotice.sections(kid.tier).forEach { section ->
            InfoCard {
                Text(section.title, style = MaterialTheme.typography.titleLarge)
                Bullets(section.lines)
            }
        }
    }
}
