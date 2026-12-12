package ro.vatra.core.connection

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.model.AllGoodRequest
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.SignalType
import ro.vatra.core.net.Net
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Rezumatul săptămânal ALL_GOOD (coloana „Țintă”): o dată la 7 zile, doar cu rețea.
 *
 * Dacă omul are cel puțin un acord ALL_GOOD activ, trimite `POST /companion/all-good` cu
 * contoarele locale (WeeklyCounters, doar numere); serverul face câte un semnal pentru fiecare
 * destinatar cu acord și îl trece prin poartă. La reușită (sau fără acord) contoarele pornesc de
 * la zero. `request_id` vine din ziua de început a perioadei: o reîncercare nu dublează rezumatul.
 * Un minor nu trimite niciodată (principiul 6; serverul l-ar respinge oricum).
 */
class AllGoodWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        send()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w(TAG, "Fără rețea; reîncerc (${e.javaClass.simpleName})")
        Result.retry()
    } catch (e: HttpException) {
        Log.w(TAG, "Serverul a răspuns ${e.code()}")
        if (e.code() >= SERVER_ERROR) Result.retry() else Result.failure()
    } catch (e: SerializationException) {
        Log.w(TAG, "Răspuns neînțeles (${e.javaClass.simpleName})")
        Result.failure()
    }

    private suspend fun send(): Result {
        val member = Session.member()
        if (Session.token() == null || member == null || member.isMinor) return Result.success()
        val snapshot = WeeklyCounters.snapshot(applicationContext)
        if (Net.api().consents().none(::isActiveSummary)) {
            WeeklyCounters.clear(applicationContext, snapshot)
            Log.i(TAG, "Niciun acord pentru rezumat; perioada pornește din nou")
            return Result.success()
        }
        val response = Net.api().allGood(
            AllGoodRequest(
                requestId = "$REQUEST_PREFIX${snapshot.since}",
                periodDays = snapshot.periodDays(),
                messagesChecked = snapshot.messagesChecked,
                warnings = snapshot.warnings,
                helpRequests = snapshot.helpRequests,
            ),
        )
        WeeklyCounters.clear(applicationContext, snapshot)
        Log.i(TAG, "Rezumat trimis: sent=${response.sent} rejected=${response.rejected}")
        return Result.success()
    }

    companion object {
        private const val TAG = "VatraAllGood"
        private const val UNIQUE_PERIODIC = "vatra-all-good"
        private const val REQUEST_PREFIX = "allgood-"
        private const val PERIOD_DAYS = 7L
        private const val BACKOFF_MINUTES = 15L
        private const val SERVER_ERROR = 500

        fun isActiveSummary(consent: ConsentOut): Boolean =
            consent.signalType == SignalType.ALL_GOOD && consent.revokedAt == null

        /** O dată la 7 zile, doar cu rețea; KEEP: programarea existentă rămâne. */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val periodic = PeriodicWorkRequestBuilder<AllGoodWorker>(PERIOD_DAYS, TimeUnit.DAYS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
        }
    }
}
