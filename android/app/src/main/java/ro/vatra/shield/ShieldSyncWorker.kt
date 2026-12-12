package ro.vatra.shield

import android.content.Context
import android.database.SQLException
import android.util.Log
import androidx.room.withTransaction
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
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.db.ShieldDomain
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.ShieldMetaKeys
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.Category
import ro.vatra.core.model.MINOR_BLOCKED_CATEGORIES
import ro.vatra.core.model.ShieldAction
import ro.vatra.core.model.ShieldListsResponse
import ro.vatra.core.model.VerdictSource
import ro.vatra.core.model.isValidDomain
import ro.vatra.core.net.Net
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Lista dinamică: `GET /shield/lists?since=N` → `add` intră în Room (ShieldDomain, BLOCK), iar fiecare
 * domeniu din `remove` devine o excepție (ShieldDomain ALLOW, sursa REVIEW), apoi se salvează `version` în
 * ShieldMetaKeys.LISTS_VERSION. Serviciul scutului observă tabelul, deci regulile se schimbă fără repornire.
 *
 * `remove` înseamnă „serverul nu mai blochează domeniul”: deblocat de recenzent sau scos din lista ONJN.
 * Domeniul poate fi încă în listele din assets, deci nu ajunge să ștergem rândul din Room: excepția
 * [ShieldRules] acoperă intrarea din assets pentru același nume (vezi ShieldRules.decide).
 *
 * `since=0` întoarce instantaneul complet: atunci rândurile cu source AI/REVIEW se șterg toate și se pun
 * cele din `add`. Dacă serverul răspunde cu o versiune mai mică decât cea salvată (baza lui a fost
 * refăcută, de exemplu după `seed --reset`), se cere din nou instantaneul complet. Ruta cere `is_minor`:
 * pe alt rol nu se cheamă, iar un 403 se trece în liniște, fără reîncercări. La 401, [onSessionLost]: pe televizor
 * se șterge tot și se redeschide YouTube-ul, pe telefon nu se schimbă nimic.
 */
class ShieldSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        if (Session.token() == null || Session.member()?.isMinor != true) {
            // Ruta cere is_minor: pe telefonul unui adult sau fără familie nu avem ce cere.
            Log.i(TAG, "Telefonul nu e al unui minor din familie; lista dinamică nu se sincronizează")
            Result.success()
        } else {
            val token = Session.token()
            try {
                sync()
            } catch (e: HttpException) {
                if (e.code() == UNAUTHORIZED && Session.token() == token) onSessionLost(applicationContext)
                throw e
            }
            Result.success()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w(TAG, "Sincronizarea listelor a eșuat (rețea); reîncerc", e)
        Result.retry()
    } catch (e: HttpException) {
        when {
            e.code() >= SERVER_ERROR -> {
                Log.w(TAG, "Serverul a răspuns ${e.code()} la /shield/lists; reîncerc")
                Result.retry()
            }
            e.code() == FORBIDDEN -> {
                // Alt rol decât minor: în liniște, fără reîncercări.
                Log.i(TAG, "Lista dinamică e doar pentru minori (403); nu reîncerc")
                Result.success()
            }
            else -> {
                Log.e(TAG, "Serverul a refuzat /shield/lists (${e.code()})")
                Result.failure()
            }
        }
    } catch (e: SerializationException) {
        Log.e(TAG, "Răspuns neașteptat la /shield/lists", e)
        Result.failure()
    } catch (e: SQLException) {
        Log.e(TAG, "Lista dinamică nu s-a putut salva", e)
        Result.retry()
    }

    private suspend fun sync() {
        val db = VatraDb.get(applicationContext)
        val since = db.shieldMeta().get(ShieldMetaKeys.LISTS_VERSION)?.toIntOrNull() ?: 0
        val response = Net.api().shieldLists(since)
        when {
            // since=0 întoarce instantaneul complet: înlocuiește toată lista dinamică.
            since == 0 -> apply(db, response, replaceAll = true)
            response.version < since -> {
                Log.i(TAG, "Versiunea listelor a scăzut pe server; iau lista dinamică de la zero")
                apply(db, Net.api().shieldLists(0), replaceAll = true)
            }
            else -> apply(db, response, replaceAll = false)
        }
    }

    private suspend fun apply(db: VatraDb, response: ShieldListsResponse, replaceAll: Boolean) {
        val additions = response.add.mapNotNull { entry ->
            val domain = ShieldRules.normalize(entry.domain)
            if (!isValidDomain(domain)) return@mapNotNull null
            val action = if (entry.category in MINOR_BLOCKED_CATEGORIES) ShieldAction.BLOCK else ShieldAction.ALLOW
            ShieldDomain(domain, entry.category, VerdictSource.AI, action)
        }
        val removals = response.remove.map(ShieldRules::normalize).filter(::isValidDomain)
        // Excepția înlocuiește (aceeași cheie) un BLOCK primit mai devreme pentru domeniu.
        val exceptions = removals.map { ShieldDomain(it, Category.NONE, VerdictSource.REVIEW, ShieldAction.ALLOW) }
        val skipped = response.add.size - additions.size
        db.withTransaction {
            val dao = db.shieldDomains()
            if (replaceAll) {
                dao.all().filter { it.source in SERVER_SOURCES }.map { it.domain }
                    .chunked(SQL_CHUNK).forEach { dao.deleteAll(it) }
            }
            exceptions.chunked(SQL_CHUNK).forEach { dao.upsertAll(it) }
            if (additions.isNotEmpty()) dao.upsertAll(additions)
            db.shieldMeta().put(ShieldMeta(ShieldMetaKeys.LISTS_VERSION, response.version.toString()))
        }
        Log.i(TAG, "Lista dinamică: +${additions.size} −${removals.size} (ignorate $skipped), versiunea ${response.version}")
    }

    companion object {
        private const val TAG = "VatraShield"
        private const val UNIQUE_NOW = "shield_sync_now"
        private const val UNIQUE_PERIODIC = "shield_sync_periodic"
        private const val PERIOD_MINUTES = 15L          // minimul permis de WorkManager
        private const val BACKOFF_SECONDS = 30L
        private const val SERVER_ERROR = 500
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
        private const val SQL_CHUNK = 500               // sub limita de variabile SQLite

        /** Rândurile venite de la server (inclusiv excepțiile din `remove`); la since=0 se înlocuiesc toate. */
        private val SERVER_SOURCES = setOf(VerdictSource.AI, VerdictSource.REVIEW)

        /** O sincronizare acum (la pornirea scutului) și una la fiecare 15 minute. */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val workManager = WorkManager.getInstance(context.applicationContext)
            val now = OneTimeWorkRequestBuilder<ShieldSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_NOW, ExistingWorkPolicy.REPLACE, now)
            val periodic = PeriodicWorkRequestBuilder<ShieldSyncWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
        }
    }
}
