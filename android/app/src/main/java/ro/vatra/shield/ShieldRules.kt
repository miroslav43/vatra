package ro.vatra.shield

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.vatra.BuildConfig
import ro.vatra.core.db.ShieldDomain
import ro.vatra.core.model.Category
import ro.vatra.core.model.MINOR_BLOCKED_CATEGORIES
import ro.vatra.core.model.ShieldAction
import ro.vatra.core.net.TrustedClock
import java.io.IOException
import java.util.Locale

/**
 * Decizia scutului pentru un nume întrebat.
 *
 * @property listed numele (sau un domeniu-părinte) este într-o listă: din assets sau din Room.
 * @property suspicious numele trece filtrul local de cuvinte; contează doar dacă nu e în liste.
 * @property matched intrarea din listă care s-a potrivit (ex. `exemplu.com`), dacă există.
 */
data class ShieldDecision(
    val action: ShieldAction,
    val category: Category,
    val listed: Boolean,
    val suspicious: Boolean,
    val matched: String? = null,
) {
    /** Domeniu necunoscut, dar suspect: PERMIS acum, clasificat în fundal (o singură dată pe sesiune). */
    val shouldClassify: Boolean get() = action == ShieldAction.ALLOW && !listed && suspicious

    companion object {
        val ALLOW_UNKNOWN = ShieldDecision(ShieldAction.ALLOW, Category.NONE, listed = false, suspicious = false)
    }
}

/**
 * Regulile scutului: listele din `assets/shield/` + lista dinamică din Room (ShieldDomain).
 * Un rând ALLOW din Room (din `remove` la `GET /shield/lists`) e o excepție: intrarea din assets cu
 * exact același nume nu mai blochează. Nu acoperă alte reguli: un subdomeniu listat separat sau un
 * domeniu-părinte blocat (în assets sau în Room) blochează în continuare. Pe dubiu, telefonul e mai strict.
 *
 * AI-ul clasifică, regulile blochează: aici nu ajunge niciun model, doar liste. Blocăm numai
 * categoriile din MINOR_BLOCKED_CATEGORIES (pariuri, adulți). Potrivirea se face pe domeniu și pe sufix:
 * `m.casino.exemplu.com` se potrivește cu `exemplu.com`. Sufixele se formează din etichetele citite din
 * pachet, nu dintr-un șir despărțit după „.”: o etichetă cu „.” sau cu alți octeți în ea nu intră în
 * potrivire, iar `\x01.exemplu.com` se blochează tot ca `exemplu.com`.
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

    /**
     * Doar pe televizor (BuildConfig.TV): YouTube-ul oficial, închis pentru restul televizorului. Video-urile
     * aprobate merg mai departe în Vatra, pe care ShieldVpnService o ține în afara VPN-ului.
     */
    private val YOUTUBE_DOMAINS = setOf(
        "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "youtubei.googleapis.com", "youtube-nocookie.com",
    )
    private const val PAUSE_PREFS = "vatra_shield_pause"
    private const val PAUSE_KEY = "until_ms"

    /**
     * „Pauză pentru adulți”: până atunci scutul de pe televizor nu blochează și nu clasifică nimic. Se compară cu
     * ora serverului; cât nu o știm (după o repornire, până răspunde serverul), pauza nu se aplică.
     */
    @Volatile
    private var pausedUntilMs = 0L

    private class Snapshot(
        val staticLists: Map<String, Category>,
        val dynamic: Map<String, ShieldDomain>,
    ) {
        /** Domeniul nu mai e blocat pe server (deblocat de recenzent sau scos din ONJN): ShieldSyncWorker. */
        fun isException(domain: String): Boolean = dynamic[domain]?.action == ShieldAction.ALLOW

        fun isDynamicBlock(domain: String): Boolean =
            dynamic[domain]?.let { it.action == ShieldAction.BLOCK && it.category in MINOR_BLOCKED_CATEGORIES } == true
    }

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
            if (BuildConfig.TV) pausedUntilMs = withContext(Dispatchers.IO) { savedPause(context) }
            val lists = withContext(Dispatchers.IO) { readAssetLists(context.applicationContext) }
            setStatic(lists)
            staticLoaded = true
            Log.i(TAG, "Listele locale ale scutului: ${lists.size} domenii")
        }
    }

    /** Doar pe televizor. Se salvează, ca pauza să țină și dacă sistemul repornește serviciul; 0 o oprește. */
    fun pauseUntil(context: Context, untilMs: Long) {
        if (!BuildConfig.TV) return
        pausedUntilMs = untilMs
        if (savedPause(context) == untilMs) return
        context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE).edit { putLong(PAUSE_KEY, untilMs) }
    }

    /** Doar pe televizor: „Pauză pentru adulți” acum (după ora serverului). Atunci nici căutarea sigură nu se impune. */
    fun pausedNow(): Boolean =
        BuildConfig.TV && pausedUntilMs > 0 && TrustedClock.isExact && TrustedClock.nowMs() < pausedUntilMs

    private fun savedPause(context: Context): Long =
        context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE).getLong(PAUSE_KEY, 0L)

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

    /**
     * Decizia pentru etichetele unei întrebări DNS (DnsQuery.labels); rapidă, fără I/O. Se potrivesc doar
     * sufixele formate din etichete valide (DnsPacket.isHostLabel), de la cel mai lung la cel mai scurt,
     * fără TLD-ul simplu. Numele invalid care nu e în liste primește ALLOW aici; tunelul îl refuză apoi.
     */
    fun decide(labels: List<String>): ShieldDecision {
        var start = labels.size
        while (start > 0 && DnsPacket.isHostLabel(labels[start - 1])) start--
        val suffixes = (start until labels.size - 1).map { labels.subList(it, labels.size).joinToString(".") }
        if (suffixes.isEmpty()) return ShieldDecision.ALLOW_UNKNOWN
        if (BuildConfig.TV) {
            if (pausedUntilMs > 0 && TrustedClock.isExact && TrustedClock.nowMs() < pausedUntilMs) return ShieldDecision.ALLOW_UNKNOWN
            suffixes.firstOrNull { it in YOUTUBE_DOMAINS }?.let {
                return ShieldDecision(ShieldAction.BLOCK, Category.NONE, listed = true, suspicious = false, matched = it)
            }
        }
        val current = snapshot

        // Un BLOCK dinamic pe orice sufix blochează (de la cel mai specific); o excepție nu acoperă un părinte blocat.
        val blockKey = suffixes.firstOrNull { current.isDynamicBlock(it) }
        val blockHit = blockKey?.let { current.dynamic[it] }
        if (blockHit != null) {
            return ShieldDecision(ShieldAction.BLOCK, blockHit.category, listed = true, suspicious = false, matched = blockKey)
        }
        val dynamicKey = suffixes.firstOrNull { current.dynamic.containsKey(it) }
        val dynamicHit = dynamicKey?.let { current.dynamic[it] }
        // O excepție de la server (`remove` → ALLOW în Room) acoperă intrarea din assets cu același nume.
        val staticKey = suffixes.firstOrNull { current.staticLists.containsKey(it) && !current.isException(it) }
        val staticHit = staticKey?.let { current.staticLists[it] }
        if (staticHit != null && staticHit in MINOR_BLOCKED_CATEGORIES) {
            return ShieldDecision(ShieldAction.BLOCK, staticHit, listed = true, suspicious = false, matched = staticKey)
        }
        val listed = dynamicHit != null || staticHit != null
        val category = dynamicHit?.category ?: staticHit ?: Category.NONE
        // Filtrul pe nume doar pentru un nume complet valid (start == 0); altfel tunelul răspunde NXDOMAIN.
        val suspicious = start == 0 && isSuspiciousName(suffixes.first())
        return ShieldDecision(ShieldAction.ALLOW, category, listed, suspicious, matched = dynamicKey ?: staticKey)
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
