package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PhoneOut
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime

/*
 * Ce merge pe telefonul copilului. Permisiunile se dau doar de pe telefonul copilului, deci aici scrie ce nu merge
 * fără ele și îndemnul de a le porni împreună.
 */

/** Niciun telefon: ce mai e de făcut, după cât s-a făcut deja. */
@Composable
internal fun NoPhone(kid: KidOut) {
    val inFamily = kid.devices.any { it.kind == KidDeviceKind.PHONE && !it.removed }
    when {
        !inFamily -> {
            EmptyState(
                R.drawable.ic_shield,
                "Niciun telefon conectat",
                "După ce conectați telefonul copilului, aici vezi aplicațiile de pe el și cât le folosește.",
            )
            InfoCard {
                Text("Ce ai de făcut", style = MaterialTheme.typography.titleLarge)
                Bullets(KidPhoneTexts.CONNECT_STEPS)
            }
        }
        !kid.noticeSeen -> EmptyState(
            R.drawable.ic_visibility,
            "Copilul nu a citit încă informarea",
            "Telefonul e în familie, dar nu trimite nimic până când copilul nu deschide Vatra, citește ce vezi tu și " +
                "apasă „Am înțeles”.",
        )
        else -> EmptyState(
            R.drawable.ic_shield,
            "Telefonul nu a trimis încă nimic",
            "Deschideți Vatra pe telefonul copilului. Dacă lista nu apare aici în câteva minute, actualizați Vatra acolo.",
        )
    }
}

/** Un telefon: când a trimis ultima dată și ce nu merge pe el. */
@Composable
internal fun PhoneStatusCard(phone: PhoneOut, messagesOn: Boolean) {
    val silent = KidPhoneTexts.isSilent(phone)
    val missing = KidPhoneTexts.missing(phone, messagesOn)
    val works = !silent && missing.isEmpty()
    InfoCard(color = if (works) VatraColors.Paper else VatraColors.EmberContainer) {
        Text(phone.label, style = MaterialTheme.typography.titleLarge)
        SecondaryText("A trimis ultima dată: ${formatLocalTime(phone.reportedAt)}")
        if (works) StatusPill("Totul e pornit", VatraColors.Safe, VatraColors.SafeContainer, R.drawable.ic_check_circle)
        if (silent) {
            ProblemRow(KidPhoneTexts.SILENT)
            Text(KidPhoneTexts.SILENT_ADVICE, style = MaterialTheme.typography.bodyLarge)
        }
        missing.forEach { ProblemRow(it) }
        if (missing.isNotEmpty()) Text(KidPhoneTexts.TURN_ON_TOGETHER, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ProblemRow(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = VatraColors.Attention,
            modifier = Modifier.size(22.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
