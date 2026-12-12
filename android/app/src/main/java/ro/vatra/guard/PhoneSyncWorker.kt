package ro.vatra.guard

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.shield.KidZone
import ro.vatra.ui.theme.UiResult
import java.util.concurrent.TimeUnit

/**
 * Trimite o dată pe oră ce aplicații are telefonul copilului, cât le folosește și ce permisiuni sunt pornite, apoi
 * păstrează regulile din răspuns. Merge și cu scutul oprit: tocmai atunci tutorele trebuie să vadă că ceva lipsește.
 *
 * Programat doar pe telefonul unui copil. Dacă telefonul ajunge la altcineva, se oprește singur și uită regulile.
 */
class PhoneSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!PhoneZone.isKidPhone()) {
            // O sesiune care nu poate fi citită acum nu înseamnă că telefonul e al altcuiva.
            if (Session.member()?.isMinor == false) {
                PhoneZone.forget(applicationContext)
                WorkManager.getInstance(applicationContext).cancelUniqueWork(UNIQUE_PERIODIC)
            }
            return Result.success()
        }
        KidZone.refresh(applicationContext)
        val result = PhoneZone.report(applicationContext)
        return if (result is UiResult.Error && isTemporary(result) && runAttemptCount < MAX_RETRIES) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    /** Fără rețea sau cu serverul căzut. La un refuz nu are rost să insistăm; încearcă peste o oră. */
    private fun isTemporary(error: UiResult.Error): Boolean = error.httpCode == null || error.httpCode >= SERVER_ERROR

    companion object {
        private const val UNIQUE_NOW = "phone_sync_now"
        private const val UNIQUE_PERIODIC = "phone_sync_periodic"
        private const val PERIOD_HOURS = 1L
        private const val BACKOFF_SECONDS = 30L
        private const val MAX_RETRIES = 5
        private const val SERVER_ERROR = 500

        /** Acum și apoi în fiecare oră. Se cheamă doar pe telefonul unui copil. */
        fun schedule(context: Context) {
            if (BuildConfig.TV) return
            val periodic = PeriodicWorkRequestBuilder<PhoneSyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setInitialDelay(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online())
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
            now(context)
        }

        /** O dată, când s-a schimbat o permisiune sau o aplicație. [delaySeconds] adună mai multe schimbări la un loc. */
        fun now(context: Context, delaySeconds: Long = 0) {
            if (BuildConfig.TV) return
            val request = OneTimeWorkRequestBuilder<PhoneSyncWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_NOW, ExistingWorkPolicy.REPLACE, request)
        }

        private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}
