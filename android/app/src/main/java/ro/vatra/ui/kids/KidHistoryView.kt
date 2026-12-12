package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.HistoryDay
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

private const val WEEK_DAYS = 7
private const val ALL_DAYS = 30

/**
 * Istoricul pe zile (ultima săptămână sau toate cele 30 de zile) și ștergerea lui. [heavyOnly]: doar căutările pe
 * teme grele, deschis din profil, ca tutorele să vadă din ce vin cifrele de acolo.
 */
@Composable
fun KidHistoryView(kid: KidOut, onBack: () -> Unit, heavyOnly: Boolean = false) {
    var range by rememberSaveable { mutableIntStateOf(WEEK_DAYS) }
    var onlyHeavy by rememberSaveable { mutableStateOf(heavyOnly) }
    var days by remember { mutableStateOf<List<HistoryDay>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("istoricul") { history(kid.id, range) }) {
            is UiResult.Ok -> {
                days = result.value.days
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    KidsRefresh(key = range, block = reload)
    val actions = rememberKidActions(reload)

    if (confirmClear) {
        ConfirmDialog(
            title = "Ștergi tot istoricul?",
            text = "Se șterg video-urile, căutările și încercările blocate de până acum. Nu se pot aduce înapoi.",
            confirm = "Șterge",
            onConfirm = { actions.run("Am șters istoricul.", { kidCall("ștergerea istoricului") { clearHistory(kid.id) } }) },
            onDismiss = { confirmClear = false },
        )
    }

    VatraScreen(title = "Istoric", onBack = onBack) {
        Text(
            "Se păstrează 30 de zile. ${kid.displayName} știe că îl vezi.",
            style = MaterialTheme.typography.bodyLarge,
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        SmallLink(
            if (onlyHeavy) "Arată tot istoricul" else "Doar căutările pe teme grele",
            onClick = { onlyHeavy = !onlyHeavy },
        )
        val current = days
        val shown = if (onlyHeavy) current?.map { day -> day.copy(items = day.items.filter { it.theme != null }) } else current
        when {
            shown == null -> if (error == null) LoadingBlock()
            onlyHeavy && shown.all { it.items.isEmpty() } ->
                Text("Nicio căutare pe teme grele în perioada aceasta.", style = MaterialTheme.typography.bodyLarge)
            shown.all { it.items.isEmpty() && it.watchMinutes == 0 } ->
                Text("Nimic în perioada aceasta.", style = MaterialTheme.typography.bodyLarge)
            onlyHeavy -> shown.filter { it.items.isNotEmpty() }.forEach { DayCard(it, showMinutes = false) }
            else -> shown.filter { it.items.isNotEmpty() || it.watchMinutes > 0 }.forEach { DayCard(it) }
        }
        if (range == WEEK_DAYS) SmallLink("Arată toate cele 30 de zile", onClick = { range = ALL_DAYS })
        if (!current.isNullOrEmpty()) {
            SecondaryButton("Șterge istoricul", enabled = !actions.busy, onClick = { confirmClear = true })
        }
    }
}

@Composable
private fun DayCard(day: HistoryDay, showMinutes: Boolean = true) {
    InfoCard {
        Text(KidTexts.day(day.day), style = MaterialTheme.typography.titleLarge)
        if (showMinutes) Text("YouTube: ${KidTexts.minutes(day.watchMinutes)}", style = MaterialTheme.typography.bodyMedium)
        day.items.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    KidTexts.historyTitle(entry),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (entry.kind == KidEventKind.BLOCKED) VatraColors.Danger else VatraColors.Ink,
                )
                entry.theme?.let {
                    Text("Temă grea: ${it.label}", style = MaterialTheme.typography.bodySmall, color = VatraColors.Attention)
                }
                Text(KidTexts.historyDetail(entry), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
