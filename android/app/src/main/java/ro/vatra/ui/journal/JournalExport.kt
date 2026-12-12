package ro.vatra.ui.journal

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import ro.vatra.core.db.JournalDao
import ro.vatra.core.net.Net
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate

private const val TAG = "VatraJournalExport"
const val JOURNAL_CSV_MIME = "text/csv"

/** Rezultatul exportului: mesajul pentru om și dacă e o eroare. */
data class ExportOutcome(val message: String, val isError: Boolean)

/** Numele propus în dialogul de salvare: „jurnal-vatra-2026-12-12.csv”. */
fun journalFileName(today: LocalDate = LocalDate.now()): String = "jurnal-vatra-$today.csv"

/**
 * „Exportă jurnalul”: CSV-ul de la server (`GET /me/journal/export`, tot istoricul) sau, fără rețea,
 * cel făcut din copia de pe telefon ([JournalCsv], aceleași coloane), scris în fișierul ales de om
 * (Storage Access Framework, fără permisiuni). Logul are doar sursa și numărul de octeți.
 */
suspend fun exportJournal(context: Context, uri: Uri, dao: JournalDao): ExportOutcome =
    withContext(Dispatchers.IO) {
        val fromServer = serverCsv()
        val bytes = fromServer ?: JournalCsv.build(dao.observeAll().first())
        try {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext ExportOutcome("Nu am putut deschide fișierul ales. Încearcă din nou.", true)
            stream.use { it.write(bytes) }
            Log.i(TAG, "export source=${if (fromServer != null) "server" else "local"} bytes=${bytes.size}")
            val text = if (fromServer != null) "Am salvat jurnalul." else "Am salvat jurnalul. Serverul nu a răspuns, așa că l-am luat din copia de pe telefon."
            ExportOutcome(text, false)
        } catch (e: FileNotFoundException) {
            Log.w(TAG, "export: fișierul nu se poate deschide (${e.javaClass.simpleName})")
            ExportOutcome("Nu am putut deschide fișierul ales. Încearcă din nou.", true)
        } catch (e: IOException) {
            Log.w(TAG, "export: scrierea a eșuat (${e.javaClass.simpleName})")
            ExportOutcome("Nu am putut scrie fișierul. Verifică spațiul liber și încearcă din nou.", true)
        } catch (e: SecurityException) {
            Log.w(TAG, "export: fără acces la fișier (${e.javaClass.simpleName})")
            ExportOutcome("Nu am acces la locul ales. Alege alt loc.", true)
        }
    }

/** CSV-ul de la server, sau null fără rețea ori la o eroare (atunci se folosește copia locală). */
private suspend fun serverCsv(): ByteArray? = try {
    Net.api().journalExport().use { it.bytes() }
} catch (e: IOException) {
    Log.w(TAG, "export: serverul nu răspunde (${e.javaClass.simpleName})")
    null
} catch (e: HttpException) {
    Log.w(TAG, "export: HTTP ${e.code()}")
    null
}
