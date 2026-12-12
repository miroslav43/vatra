package ro.vatra.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/*
 * Cardul unui copil din „Copiii mei” și bucățile pe care le folosește și ecranul copilului: minutele de azi și
 * ce oprește zona să meargă.
 */

/** Un copil: ce așteaptă un răspuns, cât s-a uitat azi și ce nu merge. Tot cardul se apasă. */
@Composable
internal fun KidCard(kid: KidOut, onOpen: () -> Unit) {
    GroupedList {
        ListRow(
            title = kid.displayName,
            detail = KidTexts.tierTitle(kid.tier),
            onClick = onOpen,
            leading = { Avatar(kid.displayName, kid.id) },
        )
        Column(
            modifier = Modifier.padding(horizontal = VatraDimens.Gap).padding(bottom = VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KidWaitingPills(kid)
            WatchTime(kid)
            KidAgentTexts.card(kid)?.let { SecondaryText(it) }
            KidWarnings(kid)
        }
    }
}

/** Alertele, cererile și propunerea de treaptă, ca etichete scurte. */
@Composable
private fun KidWaitingPills(kid: KidOut) {
    if (kid.unseenAlerts == 0 && kid.openRequests == 0 && kid.tierAdvice == null) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kid.unseenAlerts > 0) {
            StatusPill(
                KidTexts.alerts(kid.unseenAlerts).replaceFirstChar(Char::uppercase),
                MaterialTheme.colorScheme.error,
                VatraColors.DangerContainer,
                R.drawable.ic_warning,
            )
        }
        if (kid.openRequests > 0) {
            StatusPill(
                "${KidTexts.requests(kid.openRequests)} de voie".replaceFirstChar(Char::uppercase),
                VatraColors.Attention,
                VatraColors.EmberContainer,
            )
        }
        if (kid.tierAdvice != null) {
            StatusPill(
                "O propunere de treaptă",
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.primaryContainer,
            )
        }
    }
}

/** Minutele de azi; bara apare doar când există o limită. */
@Composable
internal fun WatchTime(kid: KidOut) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(KidTexts.today(kid), style = MaterialTheme.typography.bodyLarge)
        val limit = kid.dailyMinutes
        if (limit != null && limit > 0) {
            val part = (kid.minutesToday.toFloat() / limit).coerceIn(0f, 1f)
            Box(modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(VatraColors.Separator)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(part)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(if (part >= 1f) VatraColors.Attention else MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

internal const val NOTICE_WAITING =
    "Nu pornește nimic până când copilul nu citește pe ecranul lui ce vezi tu și apasă „Am înțeles”."

internal const val NO_PIN_WARNING =
    "Nu ai pus un PIN. Îți trebuie ca să oprești regulile pentru adulți, pe televizor și în browser. Îl pui din " +
        "„Setări și tutori”."

internal fun noHelpersWarning(name: String): String =
    "$name nu are încă oameni de sprijin: „Ajutor acum” nu ajunge la nimeni. Se aleg de pe telefonul lui."

/**
 * Ce oprește zona să meargă sau o lasă fără plasă: copilul n-a citit informarea, n-ai pus PIN, n-are oameni de
 * sprijin (doar dacă are telefon conectat), nimic conectat sau un dispozitiv care nu mai răspunde.
 */
@Composable
internal fun KidWarnings(kid: KidOut) {
    if (!kid.noticeSeen) SecondaryText(NOTICE_WAITING)
    if (!kid.hasHelpers && KidTexts.hasPhone(kid)) WarningRow(noHelpersWarning(kid.displayName))
    if (!kid.hasPin) SecondaryText(NO_PIN_WARNING)
    if (kid.devices.isEmpty()) {
        SecondaryText("Conectează un televizor sau un browser, ori fă-i cont pentru telefon, ca să înceapă.")
    }
    kid.devices.mapNotNull(KidTexts::deviceProblem).forEach { WarningRow(it) }
}

@Composable
private fun WarningRow(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(R.drawable.ic_error),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}
