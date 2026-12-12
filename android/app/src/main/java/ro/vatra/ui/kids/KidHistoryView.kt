package ro.vatra.ui.kids

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ro.vatra.R
import ro.vatra.core.model.HistoryDay
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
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
            text = "Se șterg video-urile, căutările, încercările blocate și alertele de până acum. Nu se pot aduce înapoi.",
            confirm = "Șterge",
            onConfirm = { actions.run("Am șters istoricul.", { kidCall("ștergerea istoricului") { clearHistory(kid.id) } }) },
            onDismiss = { confirmClear = false },
            destructive = true,
        )
    }

    KidHistoryContent(
        kidName = kid.displayName,
        days = days,
        error = error,
        actions = actions,
        onBack = onBack,
        onShowAll = if (range == WEEK_DAYS) ({ range = ALL_DAYS }) else null,
        onClear = { confirmClear = true },
        heavyOnly = onlyHeavy,
        onToggleHeavy = { onlyHeavy = !onlyHeavy },
    )
}

@Composable
fun KidHistoryContent(
    kidName: String,
    days: List<HistoryDay>?,
    error: String?,
    actions: KidActions,
    onBack: () -> Unit,
    onShowAll: (() -> Unit)?,
    onClear: () -> Unit,
    heavyOnly: Boolean = false,
    onToggleHeavy: (() -> Unit)? = null,
) {
    VatraScreen(title = "Istoric", onBack = onBack) {
        SecondaryText("Se păstrează 30 de zile. $kidName știe că îl vezi.")
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        onToggleHeavy?.let {
            SmallLink(if (heavyOnly) "Arată tot istoricul" else "Doar căutările pe teme grele", onClick = it)
        }
        val filled = if (heavyOnly) {
            days?.map { day -> day.copy(items = day.items.filter { it.theme != null }) }?.filter { it.items.isNotEmpty() }
        } else {
            days?.filter { it.items.isNotEmpty() || it.watchMinutes > 0 }
        }
        when {
            filled == null -> if (error == null) LoadingBlock()
            filled.isEmpty() -> EmptyState(
                R.drawable.ic_history,
                if (heavyOnly) "Nicio căutare pe teme grele în perioada aceasta" else "Nimic în perioada aceasta",
            )
            else -> filled.forEach { DayGroup(it, showMinutes = !heavyOnly) }
        }
        onShowAll?.let { SmallLink("Arată toate cele 30 de zile", onClick = it) }
        if (!days.isNullOrEmpty()) {
            GroupedList {
                ListRow(
                    title = "Șterge istoricul",
                    titleColor = MaterialTheme.colorScheme.error,
                    enabled = !actions.busy,
                    onClick = onClear,
                    trailing = {},
                )
            }
        }
    }
}

@Composable
private fun DayGroup(day: HistoryDay, showMinutes: Boolean = true) {
    Row(verticalAlignment = Alignment.Bottom) {
        SectionTitle(KidTexts.day(day.day), modifier = Modifier.weight(1f))
        if (showMinutes) SecondaryText("YouTube: ${KidTexts.minutes(day.watchMinutes)}")
    }
    if (day.items.isEmpty()) return
    GroupedList {
        day.items.forEachIndexed { index, entry ->
            if (index > 0) RowDivider()
            val blocked = entry.kind == KidEventKind.BLOCKED
            ListRow(
                title = KidPhoneTexts.historyTitle(entry) ?: KidTexts.historyTitle(entry),
                titleColor = if (blocked) MaterialTheme.colorScheme.error else Color.Unspecified,
                // Tema grea, ca tutorele să vadă din ce vin cifrele „Căutări despre …” din profil.
                detail = listOfNotNull(entry.theme?.let { "Temă grea: ${it.label}" }, KidTexts.historyDetail(entry))
                    .joinToString(" · "),
                leading = { IconTile(historyIcon(entry.kind), historyColor(entry.kind)) },
            )
        }
    }
}

@DrawableRes
private fun historyIcon(kind: KidEventKind): Int = when (kind) {
    KidEventKind.WATCH -> R.drawable.ic_tv
    KidEventKind.SEARCH -> R.drawable.ic_chat
    KidEventKind.SITE -> R.drawable.ic_globe
    KidEventKind.BLOCKED -> R.drawable.ic_block
}

private fun historyColor(kind: KidEventKind): Color = when (kind) {
    KidEventKind.WATCH -> VatraColors.Accent
    KidEventKind.SEARCH -> VatraColors.AccentMinor
    KidEventKind.SITE -> VatraColors.InkSecondary
    KidEventKind.BLOCKED -> VatraColors.Danger
}
