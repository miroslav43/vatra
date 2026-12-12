package ro.vatra.shield

import android.content.Context
import android.database.SQLException
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ro.vatra.core.Session
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.model.NoticeSeen
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/** Zona copilului pornită de un tutore: treapta și dacă cel mic a citit informarea cerută acum. */
data class KidZoneInfo(val kidId: String, val tier: Int, val noticeVersion: Int, val noticeSeen: Boolean)

/**
 * Ce știe telefonul copilului despre zona lui, din `GET /me/kid/policy`. Răspunsul se ține pe telefon, ca textele
 * despre ce vede tutorele să rămână adevărate și fără rețea, și ca [BlockedReports] să știe dacă are voie să trimită.
 *
 * null = zona nu e pornită (409) sau încă nu știm: aplicația arată și face exact ca înainte de zona copilului.
 */
object KidZone {
    private const val TAG = "VatraKidZone"
    private const val KEY = "kid_zone"
    private const val SEPARATOR = '|'

    /** Răspunsurile care spun sigur că zona nu e pornită pentru telefonul acesta; restul păstrează ce știam. */
    private val ZONE_OFF = setOf(403, 404, 409, 501)

    fun observe(context: Context): Flow<KidZoneInfo?> =
        VatraDb.get(context.applicationContext).shieldMeta().observe(KEY)
            .map { raw -> parse(raw)?.takeIf { it.kidId == Session.member()?.id } }
            .distinctUntilChanged()

    suspend fun current(context: Context): KidZoneInfo? = try {
        val raw = VatraDb.get(context.applicationContext).shieldMeta().get(KEY)
        parse(raw)?.takeIf { it.kidId == Session.member()?.id }
    } catch (e: SQLException) {
        Log.e(TAG, "Starea zonei nu poate fi citită (${e.javaClass.simpleName})")
        null
    }

    /** Întreabă serverul și păstrează răspunsul. Pe telefonul unui adult nu întreabă nimic. */
    suspend fun refresh(context: Context) {
        if (Session.token() == null || Session.member()?.isMinor != true) return
        when (val result = uiCall(TAG, "zona copilului") { Net.kids().policy() }) {
            is UiResult.Ok -> save(context, infoOf(result.value))
            is UiResult.Error -> if (result.httpCode in ZONE_OFF) save(context, null)
        }
    }

    /** „Am înțeles” (`POST /me/kid/notice`). */
    suspend fun confirmNotice(context: Context, info: KidZoneInfo): UiResult<Unit> =
        when (val result = uiCall(TAG, "informarea") { Net.kids().noticeSeen(NoticeSeen(info.noticeVersion)) }) {
            is UiResult.Ok -> {
                save(context, info.copy(noticeSeen = true))
                UiResult.Ok(Unit)
            }
            is UiResult.Error -> result
        }

    private fun infoOf(policy: KidPolicy) =
        KidZoneInfo(policy.kidId, policy.tier, policy.noticeVersion, policy.noticeSeen)

    private suspend fun save(context: Context, info: KidZoneInfo?) {
        val value = info?.let { listOf(it.kidId, it.tier, it.noticeVersion, it.noticeSeen).joinToString(SEPARATOR.toString()) }
        try {
            VatraDb.get(context.applicationContext).shieldMeta().put(ShieldMeta(KEY, value.orEmpty()))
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
