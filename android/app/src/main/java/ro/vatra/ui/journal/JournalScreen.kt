package ro.vatra.ui.journal

import android.database.SQLException
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.db.JournalDao
import ro.vatra.core.db.JournalEntryEntity
import ro.vatra.core.db.VatraDb
import ro.vatra.core.db.toEntity
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BackLink
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.ScreenTitle
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraJournal"

/**
 * Jurnalul de transparență (principiul 10): tot ce a plecat despre mine, către cine și când.
 * Arată copia din Room imediat, apoi o înlocuiește cu `GET /me/journal` (replaceAll). Fără rețea,
 * rămâne ultima copie de pe telefon.
 */
@Composable
fun JournalScreen(nav: NavController) {
    val context = LocalContext.current
    val dao = remember { VatraDb.get(context).journal() }
    val entriesFlow = remember(dao) { dao.observeAll() }
    val entries by entriesFlow.collectAsStateWithLifecycle(initialValue = null)
    var refreshError by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var exportOutcome by remember { mutableStateOf<ExportOutcome?>(null) }
    // „Exportă jurnalul”: omul alege unde se salvează (fără permisiuni), apoi scriem CSV-ul acolo
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(JOURNAL_CSV_MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exporting = true
            exportOutcome = exportJournal(context, uri, dao)
            exporting = false
        }
    }

    LaunchedEffect(dao) {
        refreshError = refreshJournal(dao)
        refreshing = false
    }

    JournalContent(
        entries = entries,
        refreshing = refreshing,
        error = refreshError,
        exporting = exporting,
        exportOutcome = exportOutcome,
        onBack = { nav.popBackStack() },
        onExport = { exportOutcome = null; exportLauncher.launch(journalFileName()) },
    )
}

@Composable
internal fun JournalContent(
    entries: List<JournalEntryEntity>?,
    refreshing: Boolean,
    error: String?,
    exporting: Boolean,
    exportOutcome: ExportOutcome?,
    onBack: () -> Unit,
    onExport: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = VatraDimens.ScreenPadding, end = VatraDimens.ScreenPadding, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        item { BackLink(onBack = onBack) }
        item { ScreenTitle("Jurnal") }
        item {
            Text(
                "Tot ce a plecat despre tine: către cine, când și ce câmpuri. Conținutul nu pleacă niciodată.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        error?.let { message -> item { MessageBox(message, MessageKind.ERROR) } }
        when {
            entries == null || (entries.isEmpty() && refreshing) -> item { LoadingBlock() }
            entries.isEmpty() -> item { EmptyState(R.drawable.ic_history, "Nu a plecat încă nimic despre tine") }
            else -> {
                items(entries, key = { it.id }) { entry -> JournalEntryCard(entry) }
                item {
                    SecondaryButton(
                        text = if (exporting) "Salvez jurnalul…" else "Exportă jurnalul",
                        onClick = onExport,
                        enabled = !exporting,
                    )
                }
            }
        }
        exportOutcome?.let { outcome ->
            item { MessageBox(outcome.message, if (outcome.isError) MessageKind.ERROR else MessageKind.SUCCESS) }
        }
    }
}

/** @return null dacă jurnalul s-a reîmprospătat, altfel mesajul pentru om. */
private suspend fun refreshJournal(dao: JournalDao): String? {
    val result = uiCall(TAG, "jurnalul") { Net.api().journal() }
    if (result is UiResult.Error) return "${result.message} Arăt ultima copie de pe telefon."
    val fresh = (result as UiResult.Ok).value
    return try {
        dao.replaceAll(fresh.map { it.toEntity() })
        null
    } catch (e: SQLException) {
        Log.e(TAG, "Copia locală a jurnalului nu poate fi scrisă (${e.javaClass.simpleName})")
        "Nu am putut salva jurnalul pe telefon. Încearcă din nou."
    }
}
