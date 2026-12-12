package ro.vatra.shield

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.vatra.core.db.ShieldMeta
import ro.vatra.core.db.ShieldMetaKeys
import ro.vatra.core.db.VatraDb
import java.time.LocalDate

/**
 * Contorul zilnic de blocări, singura urmă locală a scutului (ARCHITECTURE.md, „Securitate și
 * confidențialitate”: domeniile cerute de minor stau doar pe telefon, ca contoare zilnice, fără istoric).
 *
 * Se ține într-o singură cheie ShieldMeta, `ShieldMetaKeys.BLOCKED_TODAY`, cu valoarea `aaaa-ll-zz|n`.
 * Nu conține domenii și nu se trimite nicăieri. O zi nouă pornește de la zero.
 */
object ShieldStats {
    private const val SEPARATOR = '|'
    private val mutex = Mutex()

    /** +1 pentru azi. Doar serviciul scutului scrie, deci un Mutex în proces ajunge. */
    suspend fun recordBlock(context: Context) {
        val dao = VatraDb.get(context).shieldMeta()
        mutex.withLock {
            val today = LocalDate.now().toString()
            val stored = parse(dao.get(ShieldMetaKeys.BLOCKED_TODAY))
            val count = if (stored?.first == today) stored.second + 1 else 1
            dao.put(ShieldMeta(ShieldMetaKeys.BLOCKED_TODAY, "$today$SEPARATOR$count"))
        }
    }

    /** Câte blocări au fost azi; 0 dacă valoarea salvată e din altă zi. */
    fun observeToday(context: Context): Flow<Int> =
        VatraDb.get(context).shieldMeta().observe(ShieldMetaKeys.BLOCKED_TODAY).map { raw ->
            val stored = parse(raw)
            if (stored?.first == LocalDate.now().toString()) stored.second else 0
        }

    private fun parse(raw: String?): Pair<String, Int>? {
        if (raw == null) return null
        val date = raw.substringBefore(SEPARATOR, missingDelimiterValue = "")
        val count = raw.substringAfter(SEPARATOR, missingDelimiterValue = "").toIntOrNull() ?: return null
        return if (date.isEmpty() || count < 0) null else date to count
    }
}
