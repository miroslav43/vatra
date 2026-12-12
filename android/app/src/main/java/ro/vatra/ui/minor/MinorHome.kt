package ro.vatra.ui.minor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.shield.KidZoneInfo
import ro.vatra.shield.ShieldTexts
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.HelpNowButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

data class MinorHomeState(
    val name: String? = null,
    val running: Boolean,
    val blockedToday: Int = 0,
    val zone: KidZoneInfo? = null,
    val helpsSomeone: Boolean = false,
    val error: String? = null,
    val privateDnsStrict: Boolean = false,
    /** Permisiunile telefonului (WP-K2); null fără zonă pornită sau cu informarea necitită. */
    val phone: PhoneSetup? = null,
)

class MinorHomeActions(
    val onStartShield: () -> Unit,
    val onHelpNow: () -> Unit,
    val onCheckMessage: () -> Unit,
    val onReadNotice: () -> Unit,
    val onRequests: () -> Unit,
    val onAboutMe: () -> Unit,
    val onPhoneSetup: () -> Unit = {},
)

/**
 * Acasă la copil: scutul mare, „Ajutor acum”, verificarea unui mesaj. Sub scut scrie mereu ce vede familia.
 * Fără puncte, serii de zile sau recompense (principiul 9).
 */
@Composable
fun MinorHomeContent(state: MinorHomeState, actions: MinorHomeActions, notices: @Composable () -> Unit = {}) {
    val noticeWaiting = state.zone != null && !state.zone.noticeSeen
    VatraScreen(title = state.name?.let { "Bună, $it" } ?: "Bună") {
        if (noticeWaiting) {
            InfoCard(color = VatraColors.EmberContainer) {
                Text("Ceva nou în zona copilului", style = MaterialTheme.typography.titleMedium)
                SecondaryButton("Citește ce vede tutorele", onClick = actions.onReadNotice)
            }
        }
        ShieldHero(state.running, state.blockedToday, actions.onStartShield)
        state.error?.let { MessageBox(it, MessageKind.ERROR) }
        if (state.privateDnsStrict) PrivateDnsWarning()
        HelpNowButton(onClick = actions.onHelpNow)
        notices()
        if (state.phone != null && !state.phone.complete) PhoneSetupCard(state.phone, actions.onPhoneSetup)
        GroupedList {
            MenuRow("Verifică un mesaj", R.drawable.ic_chat, actions.onCheckMessage, detail = "Pare ciudat? Îl citim împreună.")
            if (state.helpsSomeone) {
                RowDivider()
                MenuRow("Cererile de ajutor", R.drawable.ic_favorite, actions.onRequests, detail = "Când cineva din familie te cheamă")
            }
            if (state.zone != null) {
                RowDivider()
                MenuRow("Ce știe Vatra despre mine", R.drawable.ic_visibility, actions.onAboutMe)
            }
            if (state.phone != null && state.phone.complete) {
                RowDivider()
                MenuRow("Protecția telefonului", R.drawable.ic_shield, actions.onPhoneSetup, detail = "Totul e pornit")
            }
        }
        Text(
            KidZoneTexts.home(state.zone),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun ShieldHero(running: Boolean, blockedToday: Int, onStart: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = if (running) scheme.primary else VatraColors.Paper
    val content = if (running) VatraColors.Paper else VatraColors.Ink
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(if (running) VatraColors.Paper.copy(alpha = 0.16f) else scheme.errorContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (running) R.drawable.ic_shield_check_fill else R.drawable.ic_shield_off),
                    contentDescription = null,
                    tint = if (running) VatraColors.Paper else scheme.error,
                    modifier = Modifier.size(64.dp),
                )
            }
            Text(
                if (running) "Scutul e pornit" else "Scutul e oprit",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                if (running) ShieldTexts.blockedToday(blockedToday) else "Pornește-l ca să blocheze site-urile de pariuri și pentru adulți.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            if (!running) BigButton("Pornește scutul", onClick = onStart)
        }
    }
}
