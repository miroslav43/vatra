package ro.vatra.shield

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.ShieldMetaKeys
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.ShieldStatusRequest
import ro.vatra.core.net.Net
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Trimite starea scutului: `POST /shield/status {active}`. Atât pleacă spre familie: activ sau oprit,
 * niciodată domenii (serverul o trece prin poartă ca SHIELD_STATUS, către Ioana).
 *
 * Coada păstrează ordinea schimbărilor (APPEND_OR_REPLACE): oprit, apoi pornit ajung în ordinea asta.
 * Aceeași stare trimisă deja nu se retrimite (cheia ShieldMetaKeys.STATUS_SENT).
 */
class ShieldStatusWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!inputData.keyValueMap.containsKey(KEY_ACTIVE)) {
            Log.e(TAG, "Starea scutului lipsește din cerere")
            return Result.failure()
        }
        val active = inputData.getBoolean(KEY_ACTIVE, false)
        val meta = VatraDb.get(applicationContext).shieldMeta()
        if (meta.get(ShieldMetaKeys.STATUS_SENT) == active.toString()) return Result.success()
        return try {
            if (Session.token() == null || Session.member()?.isMinor != true) {
                Log.i(TAG, "Telefonul nu e al unui minor din familie; starea scutului nu se trimite")
                return Result.success()
            }
            val response = Net.api().shieldStatus(ShieldStatusRequest(active))
            meta.put(ShieldMeta(ShieldMetaKeys.STATUS_SENT, active.toString()))
            Log.i(TAG, "Starea scutului trimisă (active=$active, decizie=${response.decision.wire})")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Starea scutului nu a plecat (fără rețea); reîncerc", e)
            Result.retry()
        } catch (e: HttpException) {
            retryOrFail(e.code())
        } catch (e: SerializationException) {
            Log.e(TAG, "Răspuns neașteptat la /shield/status", e)
            Result.failure()
        }
    }

    /** 5xx (inclusiv 501, ruta nu e gata încă pe server) se reîncearcă; 401/403/4xx nu au cum să reușească. */
    private fun retryOrFail(code: Int): Result =
        if (code >= SERVER_ERROR) {
            Log.w(TAG, "Serverul a răspuns $code la /shield/status; reîncerc")
            Result.retry()
        } else {
            Log.e(TAG, "Serverul a refuzat starea scutului ($code)")
            Result.failure()
        }

    companion object {
        private const val TAG = "VatraShield"
        private const val KEY_ACTIVE = "active"
        private const val UNIQUE_NAME = "shield_status"
        private const val SERVER_ERROR = 500
        private const val BACKOFF_SECONDS = 30L

        /** Pune starea în coadă; pleacă atunci când există rețea. */
        fun enqueue(context: Context, active: Boolean) {
            val request = OneTimeWorkRequestBuilder<ShieldStatusWorker>()
                .setInputData(workDataOf(KEY_ACTIVE to active))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
