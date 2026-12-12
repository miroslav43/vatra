package ro.vatra.core.queue

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.app.NotificationChannels
import ro.vatra.core.db.OutboxItem
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.GateDecision
import ro.vatra.core.model.HelpRequest
import ro.vatra.core.model.HelpResponse
import ro.vatra.core.net.Net
import java.io.IOException

/**
 * Trimite o cerere din coada locală: `POST /companion/help` cu request_id-ul din Room.
 *
 * - 2xx cu decizia ALLOW → SENT + incidentId;
 * - 2xx cu decizia REJECT (poarta nu a găsit niciun destinatar) → FAILED;
 * - 4xx, în afară de 408 și 429 → FAILED (cererea nu va trece nici la reîncercare);
 * - rețea, 408, 429, 5xx → reîncercare cu backoff exponențial (aceeași cerere: serverul e idempotent).
 *
 * Logurile conțin doar requestId, codul HTTP și tipul erorii.
 */
class HelpSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val requestId = inputData.getString(KEY_REQUEST_ID)
        if (requestId.isNullOrBlank()) {
            Log.e(TAG, "Lucru fără request_id; îl abandonez")
            return Result.failure()
        }
        val outbox = VatraDb.get(applicationContext).outbox()
        val item = outbox.get(requestId)
        if (item == null) {
            Log.w(TAG, "Cererea $requestId nu mai e în coadă")
            return Result.failure()
        }
        if (item.status != DeliveryStatus.PENDING) return Result.success()
        return when (val outcome = send(item)) {
            is SendOutcome.Sent -> {
                outbox.updateStatus(requestId, DeliveryStatus.SENT, outcome.incidentId)
                Log.i(TAG, "Cererea $requestId a ajuns la server (incident ${outcome.incidentId})")
                Result.success()
            }
            is SendOutcome.Failed -> {
                outbox.updateStatus(requestId, DeliveryStatus.FAILED)
                Log.w(TAG, "Cererea $requestId nu poate fi trimisă: ${outcome.reason}")
                Result.failure()
            }
            is SendOutcome.Retry -> retryOrGiveUp(requestId, outcome.reason)
        }
    }

    private suspend fun retryOrGiveUp(requestId: String, reason: String): Result {
        if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
            VatraDb.get(applicationContext).outbox().updateStatus(requestId, DeliveryStatus.FAILED)
            Log.w(TAG, "Cererea $requestId abandonată după $MAX_ATTEMPTS încercări: $reason")
            return Result.failure()
        }
        Log.i(TAG, "Cererea $requestId se reîncearcă (încercarea ${runAttemptCount + 1}): $reason")
        return Result.retry()
    }

    private suspend fun send(item: OutboxItem): SendOutcome = try {
        val response = Net.api().help(HelpRequest(item.requestId, item.kind, item.situation))
        outcomeOf(response)
    } catch (e: HttpException) {
        classifyHttp(e.code())
    } catch (e: IOException) {
        SendOutcome.Retry("rețea (${e.javaClass.simpleName})")
    } catch (e: SerializationException) {
        SendOutcome.Retry("răspuns necunoscut (${e.javaClass.simpleName})")
    } catch (e: IllegalArgumentException) {
        SendOutcome.Failed("cerere invalidă (${e.javaClass.simpleName})")
    }

    /** Pe API 29–30 lucrul urgent rulează ca serviciu în prim-plan și are nevoie de o notificare. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.HELP)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Vatra")
            .setContentText("Trimit cererea de ajutor…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_REQUEST_ID = "request_id"
        const val TAG_WORK = "help-send"
        private const val TAG = "VatraHelpSend"
        private const val FOREGROUND_NOTIFICATION_ID = 5201
        /** Cu backoff de 10 s dublat până la plafonul WorkManager (5 h), asta înseamnă câteva zile. */
        private const val MAX_ATTEMPTS = 30
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_TOO_MANY_REQUESTS = 429

        internal fun outcomeOf(response: HelpResponse): SendOutcome = when {
            response.decision == GateDecision.REJECT -> SendOutcome.Failed("poarta a respins cererea")
            else -> SendOutcome.Sent(response.incidentId)
        }

        internal fun classifyHttp(code: Int): SendOutcome = when (code) {
            HTTP_REQUEST_TIMEOUT, HTTP_TOO_MANY_REQUESTS -> SendOutcome.Retry("HTTP $code")
            in 400..499 -> SendOutcome.Failed("HTTP $code")
            else -> SendOutcome.Retry("HTTP $code")
        }
    }
}

internal sealed interface SendOutcome {
    data class Sent(val incidentId: String?) : SendOutcome
    data class Failed(val reason: String) : SendOutcome
    data class Retry(val reason: String) : SendOutcome
}
