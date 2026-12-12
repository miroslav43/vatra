package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.AppState
import ro.vatra.core.model.Decision
import ro.vatra.core.model.KidAppOut
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LocalVatraStyle
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraColors

/*
 * Aplicațiile de pe telefonul copilului: cele de verificat, cele oprite, cele mai folosite și lista întreagă.
 * O aplicație e deschisă până o oprește cineva, deci fiecare rând spune în cuvinte în ce stare e.
 */

private const val MOST_USED = 5

/** Pot fi câteva sute, fiecare cu icoana ei de pe internet: se arată pe rând. */
private const val LIST_STEP = 30

private const val TAP_NOTE = "Apasă pe o aplicație ca să o oprești sau să o lași din nou."

/** Icoana pătrată din Google Play. */
@Composable
internal fun AppIcon(url: String?, size: Dp = 56.dp) {
    RemoteImage(url, Modifier.size(size).clip(MaterialTheme.shapes.small))
}

/** Pe prima pagină a copilului, doar când Vatra nu e sigură de o aplicație. */
@Composable
internal fun AppsToCheckCard(phone: KidPhoneOut?, onOpen: () -> Unit) {
    val count = phone?.apps.orEmpty().count { it.state == AppState.CHECK }
    if (count == 0) return
    InfoCard(color = VatraColors.EmberContainer) {
        Text(KidPhoneTexts.toCheck(count), style = MaterialTheme.typography.titleLarge)
        Text(
            "Pe telefonul copilului e ceva de care Vatra nu e sigură. Până hotărăști tu, rămâne deschis.",
            style = MaterialTheme.typography.bodyLarge,
        )
        SecondaryButton("Vezi și hotărăște", onClick = onOpen)
    }
}

/** O aplicație de care Vatra nu e sigură: ce e, de ce întreabă și cele două răspunsuri, la fel de vizibile. */
@Composable
internal fun AppCheckCard(app: KidAppOut, busy: Boolean, onDecide: (Decision) -> Unit) {
    val title = app.item.title
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.item.imageUrl)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                SecondaryText(KidPhoneTexts.kind(app))
            }
        }
        app.reason?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        KidPhoneTexts.usage(app)?.let { SecondaryText(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Sunt multe butoane la fel pe ecran: TalkBack spune și despre ce aplicație e vorba.
            SecondaryButton(
                "Oprește",
                modifier = Modifier.weight(1f).semantics { contentDescription = "Oprește: $title" },
                enabled = !busy,
                icon = R.drawable.ic_block,
                onClick = { onDecide(Decision.DENY) },
            )
            SecondaryButton(
                "Lasă",
                modifier = Modifier.weight(1f).semantics { contentDescription = "Lasă: $title" },
                enabled = !busy,
                icon = R.drawable.ic_check_circle,
                onClick = { onDecide(Decision.ALLOW) },
            )
        }
    }
}

@Composable
internal fun BlockedApps(apps: List<KidAppOut>, busy: Boolean, onAllow: (KidAppOut) -> Unit) {
    GroupedList {
        apps.forEachIndexed { index, app ->
            if (index > 0) RowDivider()
            ListRow(
                title = app.item.title,
                detail = KidPhoneTexts.blockedDetail(app),
                leading = { AppIcon(app.item.imageUrl, LocalVatraStyle.current.iconTile) },
                trailing = {
                    RowAction("Lasă", enabled = !busy, spoken = "Lasă: ${app.item.title}") { onAllow(app) }
                },
            )
        }
    }
}

@Composable
internal fun MostUsedApps(apps: List<KidAppOut>, busy: Boolean, onOpen: (KidAppOut) -> Unit) {
    val used = apps.filter { it.minutesWeek > 0 }.sortedByDescending { it.minutesWeek }.take(MOST_USED)
    SectionTitle("Cele mai folosite")
    if (used.isEmpty()) {
        SectionNote("Încă nu știm cât sunt folosite aplicațiile.")
        return
    }
    AppList(used, busy, onOpen)
    SectionNote(TAP_NOTE)
}

/** Toate, după nume. Închisă la început: de obicei ajung cele de mai sus. */
@Composable
internal fun AllApps(apps: List<KidAppOut>, busy: Boolean, onOpen: (KidAppOut) -> Unit) {
    var shown by rememberSaveable { mutableIntStateOf(0) }
    if (shown == 0) {
        SmallLink("Toate aplicațiile (${apps.size})", onClick = { shown = LIST_STEP })
        return
    }
    val sorted = remember(apps) { KidPhoneTexts.byName(apps) }
    SectionTitle("Toate aplicațiile")
    SectionNote(TAP_NOTE)
    AppList(sorted.take(shown), busy, onOpen)
    if (shown < sorted.size) {
        SmallLink("Arată mai multe (încă ${sorted.size - shown})", onClick = { shown += LIST_STEP })
    }
    SmallLink("Ascunde lista", onClick = { shown = 0 })
}

@Composable
private fun AppList(apps: List<KidAppOut>, busy: Boolean, onOpen: (KidAppOut) -> Unit) {
    GroupedList {
        apps.forEachIndexed { index, app ->
            if (index > 0) RowDivider()
            ListRow(
                title = app.item.title,
                detail = KidPhoneTexts.rowDetail(app),
                onClick = { onOpen(app) },
                enabled = !busy,
                leading = { AppIcon(app.item.imageUrl, LocalVatraStyle.current.iconTile) },
            )
        }
    }
}
