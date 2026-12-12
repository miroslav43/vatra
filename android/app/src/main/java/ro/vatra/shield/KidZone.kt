package ro.vatra.shield

import android.content.Context
import android.database.SQLException
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import ro.vatra.core.KidNotice
import ro.vatra.core.Session
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.model.NoticeSeen
import ro.vatra.core.net.Net
import ro.vatra.guard.PhoneSyncWorker
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * Zona copilului pornită de un tutore: treapta și dacă cel mic a citit informarea cerută acum, PE TELEFONUL ACESTA,
 * la treapta de acum. Confirmarea de pe televizor sau din browser nu ajunge: aici nu i s-a arătat nimic.
 */
data class KidZoneInfo(val kidId: String, val tier: Int, val noticeVersion: Int, val noticeSeen: Boolean) {

    /** Serverul cere un text mai nou decât cel din aplicație: în loc de „Am înțeles”, [KidNotice.UPDATE_FIRST]. */
    val needsUpdate: Boolean get() = KidNotice.isOutdated(noticeVersion)
}

/**
 * Ce știe telefonul copilului despre zona lui, din `GET /me/kid/policy`. Răspunsul se ține pe telefon, ca textele
 * despre ce vede tutorele să rămână adevărate și fără rețea, și ca [BlockedReports] să știe dacă are voie să trimită.
 *
 * null = zona nu e pornită (409) sau încă nu știm: aplicația arată și face exact ca înainte de zona copilului.
 */
object KidZone {
    private const val TAG = "VatraKidZone"
    private const val KEY = "kid_zone"
    private const val KEY_SHOWN = "kid_notice_here"
    private const val SEPARATOR = '|'

    /** Răspunsurile care spun sigur că zona nu e pornită pentru telefonul acesta; restul păstrează ce știam. */
    private val ZONE_OFF = setOf(403, 404, 409, 501)

    fun observe(context: Context): Flow<KidZoneInfo?> =
        VatraDb.get(context.applicationContext).shieldMeta().let { meta ->
            combine(meta.observe(KEY), meta.observe(KEY_SHOWN), ::mine).distinctUntilChanged()
        }

    suspend fun current(context: Context): KidZoneInfo? = try {
        val meta = VatraDb.get(context.applicationContext).shieldMeta()
        mine(meta.get(KEY), meta.get(KEY_SHOWN))
    } catch (e: SQLException) {
        Log.e(TAG, "Starea zonei nu poate fi citită (${e.javaClass.simpleName})")
        null
    }

    /** Zona copilului acestuia, cu `noticeSeen` adevărat doar dacă informarea a fost citită și aici. */
    private suspend fun mine(raw: String?, shown: String?): KidZoneInfo? {
        val info = parse(raw)?.takeIf { it.kidId == Session.member()?.id } ?: return null
        val (kidId, version, tier) = shown?.split(SEPARATOR)?.takeIf { it.size == 3 } ?: return info.copy(noticeSeen = false)
        val here = kidId == info.kidId && (version.toIntOrNull() ?: 0) >= info.noticeVersion && (tier.toIntOrNull() ?: 0) >= info.tier
        return info.copy(noticeSeen = info.noticeSeen && here)
    }

    /** Întreabă serverul și păstrează răspunsul. Pe telefonul unui adult nu întreabă nimic. */
    suspend fun refresh(context: Context) {
        if (Session.token() == null || Session.member()?.isMinor != true) return
        when (val result = uiCall(TAG, "zona copilului") { Net.kids().policy() }) {
            is UiResult.Ok -> save(context, infoOf(result.value))
            is UiResult.Error -> if (result.httpCode in ZONE_OFF) save(context, null)
        }
    }

    /** „Am înțeles” (`POST /me/kid/notice`), pe textul arătat aici. Dacă serverul cere unul mai nou, nu pleacă nimic. */
    suspend fun confirmNotice(context: Context, info: KidZoneInfo): UiResult<Unit> {
        if (info.needsUpdate) return UiResult.Error("${KidNotice.UPDATE_FIRST}.")
        return when (val result = uiCall(TAG, "informarea") { Net.kids().noticeSeen(NoticeSeen(KidNotice.VERSION, KidNotice.VERSION)) }) {
            is UiResult.Ok -> {
                save(context, info.copy(noticeSeen = true))
                put(context, KEY_SHOWN, listOf(info.kidId, KidNotice.VERSION, info.tier))
                PhoneSyncWorker.schedule(context)  // abia de acum are voie telefonul să spună ce aplicații are
                UiResult.Ok(Unit)
            }
            is UiResult.Error -> result
        }
    }

    private fun infoOf(policy: KidPolicy) =
        KidZoneInfo(policy.kidId, policy.tier, policy.noticeVersion, policy.noticeSeen)

    /** [info]: cum o spune serverul; null (zona nu mai e pornită) șterge și ce s-a arătat aici. */
    private suspend fun save(context: Context, info: KidZoneInfo?) {
        put(context, KEY, info?.let { listOf(it.kidId, it.tier, it.noticeVersion, it.noticeSeen) }.orEmpty())
        if (info == null) put(context, KEY_SHOWN, emptyList())
    }

    private suspend fun put(context: Context, key: String, parts: List<Any>) {
        try {
            VatraDb.get(context.applicationContext).shieldMeta().put(ShieldMeta(key, parts.joinToString(SEPARATOR.toString())))
        } catch (e: SQLException) {
            Log.e(TAG, "Starea zonei nu poate fi salvată (${e.javaClass.simpleName})")
        }
    }

    private fun parse(raw: String?): KidZoneInfo? {
        val parts = raw?.split(SEPARATOR) ?: return null
        if (parts.size != 4) return null
        val tier = parts[1].toIntOrNull() ?: return null
        val version = parts[2].toIntOrNull() ?: return null
        return KidZoneInfo(kidId = parts[0], tier = tier, noticeVersion = version, noticeSeen = parts[3].toBoolean())
    }
}
