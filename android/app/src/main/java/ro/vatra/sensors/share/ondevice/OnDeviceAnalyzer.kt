package ro.vatra.sensors.share.ondevice

import android.content.Context
import android.icu.lang.UCharacter
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import ro.vatra.core.model.CheckResponse
import java.io.IOException
import java.util.UUID

/** `rules.json` lipsește sau nu poate fi citit; verificarea pe telefon nu e posibilă. */
class RulesUnavailableException(cause: Throwable) : Exception("Regulile de pe telefon nu pot fi încărcate", cause)

/**
 * Verificarea unui mesaj făcută doar pe telefon, cu aceleași reguli ca serverul (`assets/rules/rules.json`,
 * generat din `backend/app/companions/rules.py`). Rezultatul are forma lui `POST /companion/check`,
 * cu un `check_id` local, aleator, care nu pleacă nicăieri.
 *
 * Textul nu se loghează, nu se scrie pe disc și nu pleacă de pe telefon.
 * Față de server lipsesc modelul (Mesaje, Judecător, Explicator) și Verificatorul (alertele DNSC,
 * numerele raportate), deci rezultatul e cel al serverului cu modelul oprit, minus Verificatorul.
 */
object OnDeviceAnalyzer {

    private const val TAG = "VatraOnDevice"
    private const val ASSET = "rules/rules.json"
    private const val LOCAL_ID_PREFIX = "chk_local_"

    private val json = Json { ignoreUnknownKeys = false }
    private val lock = Mutex()

    @Volatile
    private var engine: RuleEngine? = null

    /** @throws RulesUnavailableException dacă regulile din assets nu pot fi încărcate. */
    suspend fun check(context: Context, text: String): CheckResponse {
        val verdict = withContext(Dispatchers.Default) { engine(context).analyze(text) }
        return CheckResponse(
            checkId = LOCAL_ID_PREFIX + UUID.randomUUID().toString().replace("-", ""),
            risk = verdict.risk,
            patterns = verdict.patterns,
            headline = verdict.headline,
            detail = verdict.detail,
            buttonLabel = verdict.buttonLabel,
        )
    }

    private suspend fun engine(context: Context): RuleEngine = engine ?: lock.withLock {
        engine ?: withContext(Dispatchers.IO) { load(context.applicationContext) }.also { engine = it }
    }

    private fun load(context: Context): RuleEngine = try {
        val raw = context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val file = json.decodeFromString(RulesFile.serializer(), raw)
        RuleEngine(CompiledRules.from(file, isCombining = { UCharacter.getCombiningClass(it) != 0 }))
    } catch (e: IOException) {
        throw unavailable(e)
    } catch (e: SerializationException) {
        throw unavailable(e)
    } catch (e: IllegalArgumentException) {
        throw unavailable(e) // o expresie, un prag sau un mesaj greșit (PatternSyntaxException e tot aici)
    }

    private fun unavailable(cause: Exception): RulesUnavailableException {
        // Doar tipul erorii: mesajul poate cita bucăți din fișier, nu din textul omului, dar nu ne trebuie.
        Log.e(TAG, "$ASSET nu poate fi încărcat (${cause.javaClass.simpleName})")
        return RulesUnavailableException(cause)
    }
}
