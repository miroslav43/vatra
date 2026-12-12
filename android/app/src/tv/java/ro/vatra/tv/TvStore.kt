package ro.vatra.tv

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import ro.vatra.core.KidNotice
import ro.vatra.core.model.EVENTS_PER_BATCH
import ro.vatra.core.model.KidEventIn
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.net.Net
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

private const val TAG = "VatraTv"

/** Ultima politică primită: televizorul hotărăște singur și fără internet. Doar pe televizor. */
class TvStore(context: Context) {

    private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun policy(): KidPolicy? = prefs.getString(KEY_POLICY, null)?.let { decode(KidPolicy.serializer(), it) }

    fun savePolicy(policy: KidPolicy) = prefs.edit {
        putString(KEY_POLICY, Net.json.encodeToString(KidPolicy.serializer(), policy))
    }

    /** Informarea a fost citită pe televizorul ACESTA, la treapta de acum sau la una mai mare. */
    fun noticeShown(policy: KidPolicy): Boolean =
        prefs.getInt(KEY_NOTICE_VERSION, 0) >= policy.noticeVersion && prefs.getInt(KEY_NOTICE_TIER, 0) >= policy.tier

    /** Versiunea e a textului arătat de aici, nu cea cerută de server. */
    fun saveNoticeShown(tier: Int) = prefs.edit {
        putInt(KEY_NOTICE_VERSION, KidNotice.VERSION)
        putInt(KEY_NOTICE_TIER, tier)
    }

    /** Întrebarea despre blocarea YouTube-ului obișnuit apare singură o dată; apoi e în „Setări”. */
    var shieldAsked: Boolean
        get() = prefs.getBoolean(KEY_SHIELD_ASKED, false)
        set(value) = prefs.edit { putBoolean(KEY_SHIELD_ASKED, value) }

    fun clear() = prefs.edit { clear() }

    companion object {
        private const val NAME = "vatra_tv"
        private const val KEY_POLICY = "policy"
        private const val KEY_NOTICE_VERSION = "notice_version"
        private const val KEY_NOTICE_TIER = "notice_tier"
        private const val KEY_SHIELD_ASKED = "shield_asked"
    }
}

/**
 * Minutele văzute care n-au ajuns încă la server, într-un fișier mic. Un `event_id` retrimis nu se dublează pe
 * server, deci un eveniment pleacă din coadă abia după răspuns.
 */
class WatchQueue(context: Context) {

    private val file = AtomicFile(File(context.filesDir, "kid_watch.json"))
    private var events: List<KidEventIn> = load()

    @Synchronized
    fun add(event: KidEventIn) = store((events + event).takeLast(MAX_EVENTS))

    @Synchronized
    fun nextBatch(): List<KidEventIn> = events.take(EVENTS_PER_BATCH)

    @Synchronized
    fun remove(sent: List<KidEventIn>) {
        val ids = sent.mapTo(HashSet()) { it.eventId }
        store(events.filterNot { it.eventId in ids })
    }

    /** Secundele care nu sunt încă în `minutes_today`, de la începutul zilei încoace; fără început, toate. */
    @Synchronized
    fun secondsSince(dayStart: Instant?): Int =
        events.sumOf { if (dayStart == null || instantOrNull(it.at)?.isBefore(dayStart) != true) it.seconds else 0 }

    @Synchronized
    fun clear() = store(emptyList())

    private fun store(next: List<KidEventIn>) {
        events = next
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(Net.json.encodeToString(LIST, next).toByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            Log.e(TAG, "Coada de minute nu s-a putut salva (${e.javaClass.simpleName})")
        }
    }

    private fun load(): List<KidEventIn> = try {
        decode(LIST, String(file.readFully())).orEmpty()
    } catch (e: IOException) {
        emptyList()   // încă nu există
    }

    companion object {
        private const val MAX_EVENTS = 3_000   // ~2 zile de vizionare fără internet
        private val LIST = ListSerializer(KidEventIn.serializer())
    }
}

/** Orele din JSON, cu „Z” sau cu fus (`+02:00`). */
internal fun instantOrNull(raw: String): Instant? = runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()

/** null pentru o copie stricată sau dintr-o versiune veche. Logul are doar tipul erorii. */
private fun <T> decode(serializer: KSerializer<T>, raw: String): T? = try {
    Net.json.decodeFromString(serializer, raw)
} catch (e: SerializationException) {
    Log.e(TAG, "Copia locală nu poate fi citită (${e.javaClass.simpleName})")
    null
} catch (e: IllegalArgumentException) {
    Log.e(TAG, "Copia locală nu poate fi citită (${e.javaClass.simpleName})")
    null
}
