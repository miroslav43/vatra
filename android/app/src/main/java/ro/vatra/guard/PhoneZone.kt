package ro.vatra.guard

import android.content.Context
import android.database.SQLException
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.PhonePolicy
import ro.vatra.core.model.PhoneReport
import ro.vatra.core.net.Net
import ro.vatra.guard.messages.MessageGuard
import ro.vatra.guard.search.ChromeSearch
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * Regulile telefonului copilului (`/me/kid/phone`): ce e oprit și dacă se verifică mesajele. Ultimul răspuns se ține pe
 * telefon, ca un joc oprit să rămână oprit și fără rețea, iar ce nu e oprit să rămână deschis.
 *
 * Nimic nu se citește și nu pleacă înainte ca informarea să fie citită pe telefonul acesta ([KidZoneInfo.noticeSeen]).
 * Dacă informarea trebuie citită din nou, regulile știute rămân: altfel s-ar deschide totul doar amânând textul.
 */
object PhoneZone {
    private const val TAG = "VatraGuard"
    private const val KEY = "phone_policy"

    /** Răspunsurile după care trebuie aflat dacă zona mai e pornită. Orice altă eroare nu schimbă nimic. */
    private val ASK_ZONE = setOf(403, 404, 409, 501)

    /** Câte un schimb cu serverul odată: un răspuns mai vechi nu se scrie peste unul mai nou. */
    private val lock = Mutex()

    /** Regulile sunt ale unui singur copil: pe telefonul altcuiva nu înseamnă nimic. */
    @Serializable
    private data class Saved(val kidId: String, val policy: PhonePolicy)

    /** Telefonul unui copil din familie. Televizorul are regulile lui. */
    suspend fun isKidPhone(): Boolean =
        !BuildConfig.TV && Session.token() != null && Session.member()?.isMinor == true

    /** null = zona nu e pornită sau nu știm încă nicio regulă: totul e deschis. */
    fun observe(context: Context): Flow<PhonePolicy?> {
        val app = context.applicationContext
        val saved = VatraDb.get(app).shieldMeta().observe(KEY)
        // Și sesiunea: dacă telefonul trece la altcineva, regulile copilului nu mai opresc nimic.
        return combine(saved, KidZone.observe(app), Session.tokenFlow) { raw, zone, _ ->
            val me = Session.member()?.id
            mine(raw, zone?.takeIf { it.kidId == me })
        }.distinctUntilChanged()
    }

    suspend fun current(context: Context): PhonePolicy? {
        val app = context.applicationContext
        return mine(read(app), KidZone.current(app))
    }

    /** Întreabă ce e oprit acum. null = telefonul acesta nu are voie să întrebe (vezi [openZone]). */
    suspend fun refresh(context: Context): UiResult<PhonePolicy>? {
        val app = context.applicationContext
        return lock.withLock {
            val zone = openZone(app) ?: return@withLock null
            keep(app, zone, uiCall(TAG, "regulile telefonului") { Net.kids().phonePolicy() })
        }
    }

    /** Trimite aplicațiile, minutele și permisiunile de acum; răspunsul e tot cu regulile. null ca la [refresh]. */
    suspend fun report(context: Context): UiResult<PhonePolicy>? {
        val app = context.applicationContext
        return lock.withLock {
            val zone = openZone(app) ?: return@withLock null
            val phone = withContext(Dispatchers.Default) { snapshot(app) } ?: return@withLock null
            keep(app, zone, uiCall(TAG, "starea telefonului") { Net.kids().reportPhone(phone) })
        }
    }

    /** Are voie telefonul acesta să vorbească acum cu serverul? Ca la [refresh], fără să întrebe nimic. */
    suspend fun mayTalk(context: Context): Boolean = openZone(context.applicationContext) != null

    /** Telefonul nu mai e al unui copil sau zona s-a închis: regulile se șterg și mesajele nu se mai citesc. */
    suspend fun forget(context: Context) {
        val app = context.applicationContext
        if (read(app).isNullOrEmpty()) return
        write(app, "")
        MessageGuard.sync(app, false)
        ChromeSearch.remove(app)
    }

    /** Zona pornită, cu informarea citită aici. Altfel null, iar telefonul nu spune și nu întreabă nimic. */
    private suspend fun openZone(app: Context): KidZoneInfo? {
        if (!isKidPhone()) return null
        val zone = KidZone.current(app)
        if (zone == null) forget(app)
        return zone?.takeIf { it.noticeSeen }
    }

    private suspend fun keep(app: Context, zone: KidZoneInfo, result: UiResult<PhonePolicy>): UiResult<PhonePolicy> {
        when (result) {
            is UiResult.Ok -> {
                write(app, Net.json.encodeToString(Saved.serializer(), Saved(zone.kidId, result.value)))
                MessageGuard.sync(app, result.value.messagesEnabled)
                if (result.value.searchEnabled) ChromeSearch.offer(app)
            }
            is UiResult.Error -> if (result.httpCode in ASK_ZONE) {
                KidZone.refresh(app)
                if (KidZone.current(app) == null) forget(app)
            }
        }
        return result
    }

    private fun snapshot(app: Context): PhoneReport? {
        val apps = InstalledApps.read(app) ?: return null
        val usage = AppUsageReader.read(app, reported = apps.map { it.packageName }.toSet())
        return PhoneReport(GuardPermissions.snapshot(app), apps, usage)
    }

    private fun mine(raw: String?, zone: KidZoneInfo?): PhonePolicy? {
        if (zone == null || raw.isNullOrEmpty()) return null
        return try {
            Net.json.decodeFromString(Saved.serializer(), raw).takeIf { it.kidId == zone.kidId }?.policy
        } catch (e: SerializationException) {
            Log.e(TAG, "Regulile salvate nu pot fi citite (${e.javaClass.simpleName})")
            null
        }
    }

    private suspend fun read(app: Context): String? = try {
        VatraDb.get(app).shieldMeta().get(KEY)
    } catch (e: SQLException) {
        Log.e(TAG, "Regulile salvate nu pot fi citite (${e.javaClass.simpleName})")
        null
    }

    private suspend fun write(app: Context, value: String) {
        try {
            VatraDb.get(app).shieldMeta().put(ShieldMeta(KEY, value))
        } catch (e: SQLException) {
            Log.e(TAG, "Regulile nu pot fi salvate (${e.javaClass.simpleName})")
        }
    }
}
