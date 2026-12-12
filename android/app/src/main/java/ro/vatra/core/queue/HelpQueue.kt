package ro.vatra.core.queue

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import ro.vatra.core.connection.WeeklyCounters
import ro.vatra.core.db.OutboxItem
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.REQUEST_ID_PATTERN
import ro.vatra.core.model.Situation
import ro.vatra.core.model.isValidRequestId
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Coada locală pentru „Ajutor acum” și „Cere ajutor” (F4).
 *
 * Pune cererea în Room (OutboxItem, PENDING) și întoarce imediat `requestId`; trimiterea o face
 * [HelpSendWorker] prin WorkManager când există rețea (`POST /companion/help`, idempotent prin
 * request_id). Același requestId pus de două ori rămâne o singură cerere: în Room (insert IGNORE),
 * în WorkManager (unique work, KEEP) și pe server (idempotență).
 */
object HelpQueue {

    private const val TAG = "VatraHelpQueue"
    private const val WORK_PREFIX = "help-send-"
    private const val BACKOFF_SECONDS = 10L

    /**
     * @return requestId-ul cererii (cel primit sau unul nou, UUID).
     * @throws IllegalArgumentException dacă requestId nu respectă REQUEST_ID_PATTERN sau dacă
     *   HELP_REQUEST vine fără situation.
     */
    suspend fun enqueue(
        context: Context,
        kind: HelpKind,
        situation: Situation? = null,
        requestId: String = UUID.randomUUID().toString(),
    ): String {
        require(isValidRequestId(requestId)) { "request_id nu respectă $REQUEST_ID_PATTERN" }
        require(kind != HelpKind.HELP_REQUEST || situation != null) { "HELP_REQUEST cere o situație" }
        val inserted = VatraDb.get(context).outbox()
            .insert(OutboxItem(requestId = requestId, kind = kind, situation = situation))
        if (inserted == -1L) {
            Log.i(TAG, "Cererea $requestId era deja în coadă")
        } else {
            WeeklyCounters.record(context, WeeklyCounters.Counter.HELP_REQUESTS)  // rezumatul: doar numărul
        }
        schedule(context, requestId)
        return requestId
    }

    /** Starea locală a cererii (PENDING, SENT, FAILED…), cu incidentId după trimitere. */
    fun observe(context: Context, requestId: String): Flow<OutboxItem?> =
        VatraDb.get(context).outbox().observe(requestId)

    /**
     * Reprogramează cererile rămase PENDING (de exemplu, dacă procesul s-a oprit între scrierea în
     * Room și programarea lucrului). Sigur de chemat oricând: lucrul e unic pe requestId.
     */
    suspend fun resumePending(context: Context) {
        val pending = VatraDb.get(context).outbox().withStatus(DeliveryStatus.PENDING)
        pending.forEach { schedule(context, it.requestId) }
        if (pending.isNotEmpty()) Log.i(TAG, "Am reprogramat ${pending.size} cereri în așteptare")
    }

    /** Programează trimiterea: unică pe requestId, doar cu rețea, cu reîncercări exponențiale. */
    fun schedule(context: Context, requestId: String) {
        val request = OneTimeWorkRequestBuilder<HelpSendWorker>()
            .setInputData(workDataOf(HelpSendWorker.KEY_REQUEST_ID to requestId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            // Ajutorul e urgent: rulează imediat dacă sistemul permite, altfel ca lucru obișnuit.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(HelpSendWorker.TAG_WORK)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK_PREFIX + requestId, ExistingWorkPolicy.KEEP, request)
    }
}
