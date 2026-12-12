package ro.vatra.shield

import android.content.Context
import android.database.SQLException
import android.util.Log
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import ro.vatra.core.Session
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.queue.HelpSendWorker

private const val TAG = "VatraSessionLost"

/**
 * Serverul nu mai recunoaște telefonul (401: omul a fost scos din cont sau din familie) sau omul iese singur din
 * cont. Nu rămâne nimic al lui pe telefon: scutul se oprește, jurnalul local și cererile de ajutor din coadă se
 * șterg, iar sesiunea (tokenul, familia, numerele de telefon ale contactelor) se golește. Ultimul pas se face
 * oricum ar merge ceilalți: fără token, aplicația deschisă duce singură la „Intră din nou”.
 *
 * Se cheamă și din fundal (ShieldSyncWorker), deci nu atinge ecranul.
 */
internal suspend fun onSessionLost(context: Context) {
    try {
        ShieldController.stop(context)
        clearLocalData(context)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SQLException) {
        Log.e(TAG, "Datele locale nu s-au putut șterge (${e.javaClass.simpleName})")
    } catch (e: IllegalStateException) {
        Log.e(TAG, "Datele locale nu s-au putut șterge (${e.javaClass.simpleName})")
    } finally {
        withContext(NonCancellable) { Session.clear() }
    }
}

private suspend fun clearLocalData(context: Context) {
    val app = context.applicationContext
    WorkManager.getInstance(app).cancelAllWorkByTag(HelpSendWorker.TAG_WORK)
    val db = VatraDb.get(app)
    db.journal().deleteAll()
    val outbox = db.outbox()
    DeliveryStatus.entries.flatMap { outbox.withStatus(it) }.forEach { outbox.delete(it.requestId) }
}
