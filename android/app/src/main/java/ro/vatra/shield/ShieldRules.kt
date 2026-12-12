package ro.vatra.shield

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.vatra.core.db.ShieldDomain
import ro.vatra.core.model.Category
import ro.vatra.core.model.MINOR_BLOCKED_CATEGORIES
import ro.vatra.core.model.ShieldAction
import java.io.IOException
import java.util.Locale

/**
 * Decizia scutului pentru un nume întrebat.
 *
 * @property listed numele (sau un domeniu-părinte) este într-o listă: din assets sau din Room.
 * @property suspicious numele trece filtrul local de cuvinte; contează doar dacă nu e în liste.
 */
data class ShieldDecision(
    val action: ShieldAction,
    val category: Category,
    val listed: Boolean,
    val suspicious: Boolean,
) {
    /** Domeniu necunoscut, dar suspect: PERMIS acum, clasificat în fundal (o singură dată pe sesiune). */
    val shouldClassify: Boolean get() = action == ShieldAction.ALLOW && !listed && suspicious

    companion object {
        val ALLOW_UNKNOWN = ShieldDecision(ShieldAction.ALLOW, Category.NONE, listed = false, suspicious = false)
    }
}

/**
 * Regulile scutului: listele din `assets/shield/` + lista dinamică din Room (ShieldDomain).
 *
 * AI-ul clasifică, regulile blochează: aici nu ajunge niciun model, doar liste. Blocăm numai
 * categoriile din MINOR_BLOCKED_CATEGORIES (pariuri, adulți). Potrivirea se face pe domeniu și pe sufix:
 * `m.casino.exemplu.com` se potrivește cu `exemplu.com`.
 *
 * Stare imutabilă: fiecare schimbare pune un [Snapshot] nou, citit fără lock de pe firul tunelului.
 */
object ShieldRules {
    private const val TAG = "VatraShield"
    private const val ASSET_DIR = "shield"

    /** Fișierele din assets și categoria fiecăruia (docs/research/shield-lists.md). */
    private val ASSET_LISTS = listOf(
        "onjn.txt" to Category.GAMBLING,
        "gambling_test.txt" to Category.GAMBLING,
        "adult_test.txt" to Category.ADULT,
    )

    /**
     * Filtrul „merită întrebat serverul”, pe subșiruri din nume. Cele cinci din ARCHITECTURE.md
     * (`bet`, `casino`, `slot`, `pariu`, `777`), plus variante românești și sinonime evidente pentru
     * pariuri, și câteva pentru adulți. O potrivire falsă (ex. `alphabet`) costă doar o întrebare la server,
     * o singură dată pe sesiune; domeniul rămâne permis până la verdict.
     */
    val SUSPICIOUS_WORDS: List<String> = listOf(
        // pariuri și cazinouri
        "bet", "casino", "cazino", "slot", "pariu", "777", "poker", "jackpot",
        "roulette", "ruleta", "pacanele", "bingo",
        // adulți
        "porn", "xxx", "hentai", "nsfw", "escort",
    )

    /** Sufixe care nu se trimit niciodată la clasificare (rețea locală, căutări inverse). */
    private val NEVER_CLASSIFY_SUFFIXES = listOf(".arpa", ".local", ".lan", ".home", ".internal")

    private class Snapshot(
        val staticLists: Map<String, Category>,
        val dynamic: Map<String, ShieldDomain>,
    )

    @Volatile
    private var snapshot = Snapshot(emptyMap(), emptyMap())

    @Volatile
    private var staticLoaded = false
    private val loadLock = Mutex()

    /** Încarcă o dată listele din assets (cele ~3.000 de domenii stau în memorie). Sigur de chemat repetat. */
    suspend fun ensureStaticLoaded(context: Context) {
        if (staticLoaded) return
        loadLock.withLock {
            if (staticLoaded) return
            val lists = withContext(Dispatchers.IO) { readAssetLists(context.applicationContext) }
            setStatic(lists)
            staticLoaded = true
            Log.i(TAG, "Listele locale ale scutului: ${lists.size} domenii")
        }
    }

    @Synchronized
    private fun setStatic(lists: Map<String, Category>) {
        snapshot = Snapshot(lists, snapshot.dynamic)
    }

    /** Înlocuiește lista dinamică (chemată la fiecare schimbare din Room). */
    @Synchronized
    fun setDynamic(domains: List<ShieldDomain>) {
        val map = domains.associateBy { normalize(it.domain) }
        val current = snapshot
        snapshot = Snapshot(current.staticLists, map)
    }

    /** Adaugă imediat un verdict (după `classify`), înainte să-l re-emită Room. */
    @Synchronized
    fun addDynamic(domain: ShieldDomain) {
        val current = snapshot
        snapshot = Snapshot(current.staticLists, current.dynamic + (normalize(domain.domain) to domain))
    }

    /** Decizia pentru un nume întrebat; rapidă (câteva căutări în hărți), fără I/O. */
    fun decide(rawName: String): ShieldDecision {
        val name = normalize(rawName)
        if (!name.contains('.')) return ShieldDecision.ALLOW_UNKNOWN
        val current = snapshot

        val dynamicHit = lookup(name, current.dynamic)
        if (dynamicHit != null && dynamicHit.action == ShieldAction.BLOCK && dynamicHit.category in MINOR_BLOCKED_CATEGORIES) {
            return ShieldDecision(ShieldAction.BLOCK, dynamicHit.category, listed = true, suspicious = false)
        }
        val staticHit = lookup(name, current.staticLists)
        if (staticHit != null && staticHit in MINOR_BLOCKED_CATEGORIES) {
            return ShieldDecision(ShieldAction.BLOCK, staticHit, listed = true, suspicious = false)
        }
        val listed = dynamicHit != null || staticHit != null
        val category = dynamicHit?.category ?: staticHit ?: Category.NONE
        return ShieldDecision(ShieldAction.ALLOW, category, listed, suspicious = isSuspiciousName(name))
    }

    /** Filtrul local pe nume: true dacă domeniul merită întrebat serverul. */
    fun isSuspiciousName(rawName: String): Boolean {
        val name = normalize(rawName)
        if (NEVER_CLASSIFY_SUFFIXES.any { name.endsWith(it) }) return false
        return SUSPICIOUS_WORDS.any { name.contains(it) }
    }

    /** Litere mici, fără spații, fără punct final și fără `www.` la început (regulile din shield-lists.md). */
    fun normalize(raw: String): String =
        raw.trim().trimEnd('.').lowercase(Locale.ROOT).removePrefix("www.")

    /** Caută numele și apoi fiecare domeniu-părinte, fără să coboare la TLD-ul simplu (`com`). */
    private fun <T> lookup(name: String, map: Map<String, T>): T? {
        if (map.isEmpty()) return null
        var candidate = name
        while (true) {
            map[candidate]?.let { return it }
            val dot = candidate.indexOf('.')
            if (dot < 0) return null
            candidate = candidate.substring(dot + 1)
            if (!candidate.contains('.')) return null
        }
    }

    private fun readAssetLists(context: Context): Map<String, Category> {
        val result = HashMap<String, Category>(4096)
        for ((file, category) in ASSET_LISTS) {
            val path = "$ASSET_DIR/$file"
            try {
                context.assets.open(path).bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("#") }
                        .map(::normalize)
                        .filter { it.contains('.') }
                        .forEach { result.putIfAbsent(it, category) }
                }
            } catch (e: IOException) {
                // O listă lipsă nu oprește scutul; celelalte rămân active. Fără domenii în log.
                Log.e(TAG, "Nu pot citi lista $path din assets", e)
            }
        }
        return result
    }
}
