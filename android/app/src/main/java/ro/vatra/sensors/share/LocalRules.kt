package ro.vatra.sensors.share

import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk
import java.text.Normalizer
import java.util.Locale

/** Rezultatul verificării făcute doar pe telefon, când serverul nu răspunde. */
data class LocalVerdict(
    val risk: Risk,
    val patterns: List<Pattern>,
    val headline: String,
    val detail: String,
)

/**
 * Șase reguli locale pentru cazul fără rețea (F2). Sunt mai simple decât agenții de pe server,
 * de aceea rezultatul se arată marcat „Verificare fără internet”.
 *
 * Textul se normalizează (litere mici, fără diacritice, spații simple) și nu se loghează.
 *  1. număr schimbat (și, dacă cere bani, cerere de bani);
 *  2. cerere de cod / PIN / parolă (o cerere, nu un avertisment de tipul „nu dați codul”);
 *  3. „cont sigur” sau mutarea banilor;
 *  4. link + taxă / plată / card (plus taxă de curier, dacă e vorba de colet);
 *  5. premiu sau câștig;
 *  6. urgență + bani.
 */
object LocalRules {

    private val CHANGED_NUMBER = Regex(
        """\b(mi-?am schimbat (numarul|telefonul)|am (un )?(numar|telefon) nou|numarul (meu )?(nou|schimbat)""" +
            """|noul (meu )?numar|asta e numarul meu nou|mi-?am (pierdut|stricat|spart) telefonul""" +
            """|telefonul (mi )?s-?a (stricat|pierdut|spart))\b""",
    )
    private val MONEY = Regex(
        """\b(lei|ron|euro|eur|bani|banii|banuti|suma|transfer|transferul|transfera|transferati|vireaza|virati""" +
            """|imprumut|imprumuta|plateste|platiti|achita|achitati|depune|depuneti)\b|\d[\d.,]*\s*(de\s+)?(lei|ron|euro|eur|€)""",
    )
    private val URGENCY = Regex(
        """\b(urgent|urgenta|imediat|repede|cat mai repede|acum|astazi|in (cel mult )?\d+ (de )?(ore|minute)""" +
            """|ultima (sansa|zi)|va fi (blocat|suspendat|inchis)|este (blocat|suspendat))\b""",
    )
    private val CODE = Regex("""\b(cod|codul|coduri|codurile|pin|pin-ul|pinul|parola|parolei|cvv|otp)\b""")
    private val CODE_REQUEST_VERB = Regex(
        """\b(spune|spune-mi|spuneti|spuneti-mi|trimite|trimite-mi|trimiteti|da-mi|dati-mi|comunica|comunicati""" +
            """|dicteaza|dictati|citeste|citeste-mi|cititi|introdu|introduceti|confirma|confirmati|transmite""" +
            """|transmiteti|furnizati|am nevoie de)\b""",
    )
    private val NEGATION = Regex("""(nu|nu-l|nu-i|nu-mi|niciodata|nimanui|nimeni)""")
    private val SAFE_ACCOUNT = Regex(
        """\b(cont(ul)? (sigur|securizat|de siguranta|protejat|special)|muta(ti)? (toti )?banii""" +
            """|transfera(ti)? (toti )?banii|banii (dvs|tai|dumneavoastra) (sunt|nu mai sunt) in (pericol|siguranta))\b""",
    )
    private val LINK = Regex("""(https?://|www\.|\b[a-z0-9-]+\.(ro|com|net|org|info|xyz|top|site|online|link|click|ly|me)\b)""")
    private val FEE = Regex(
        """\b(taxa|taxe|taxei|plata|platiti|plateste|achita|achitati|card|cardul|cardului|datele|actualiza|actualizati""" +
            """|confirma|confirmati|vama|ramburs)\b""",
    )
    private val COURIER = Regex("""\b(colet|coletul|coletului|curier|curierul|livrare|livrarea|awb|posta|fan|sameday|cargus)\b""")
    private val PRIZE = Regex(
        """\b(ai castigat|ati castigat|castigator|castigatorul|castigatoare|premiu|premiul|marele premiu|voucher""" +
            """|tombola|extragere|ai fost (ales|aleasa|selectat|selectata)|ati fost (ales|aleasa|selectat|selectata))\b""",
    )

    /** Prioritatea pentru titlu și explicație: primul tipar găsit din lista asta dă textul. */
    private val PRIORITY = listOf(
        Pattern.SAFE_ACCOUNT, Pattern.CODE_REQUEST, Pattern.CHANGED_NUMBER, Pattern.PHISHING_LINK,
        Pattern.COURIER_FEE, Pattern.URGENT_MONEY, Pattern.PRIZE,
    )

    private const val NEGATION_WINDOW = 30
    private const val NEGATION_WORDS = 3
    private const val CODE_WINDOW = 40

    fun check(text: String): LocalVerdict {
        val normalized = normalize(text)
        val patterns = detect(normalized)
        if (patterns.isEmpty()) {
            return LocalVerdict(
                risk = Risk.NONE,
                patterns = emptyList(),
                headline = "Nu am observat nimic suspect",
                detail = "Dacă totuși ai îndoieli, sună pe cineva cunoscut înainte să faci ceva.",
            )
        }
        val main = PRIORITY.first { it in patterns }
        return LocalVerdict(
            risk = riskOf(patterns, normalized),
            patterns = patterns,
            headline = headlineOf(main),
            detail = detailOf(main),
        )
    }

    private fun detect(text: String): List<Pattern> {
        val found = linkedSetOf<Pattern>()
        val money = MONEY.containsMatchIn(text)
        if (CHANGED_NUMBER.containsMatchIn(text)) {
            found += Pattern.CHANGED_NUMBER
            if (money) found += Pattern.URGENT_MONEY
        }
        if (isCodeRequest(text)) found += Pattern.CODE_REQUEST
        if (SAFE_ACCOUNT.containsMatchIn(text)) found += Pattern.SAFE_ACCOUNT
        if (LINK.containsMatchIn(text) && FEE.containsMatchIn(text)) {
            found += Pattern.PHISHING_LINK
            if (COURIER.containsMatchIn(text)) found += Pattern.COURIER_FEE
        }
        if (PRIZE.containsMatchIn(text)) found += Pattern.PRIZE
        if (money && URGENCY.containsMatchIn(text)) found += Pattern.URGENT_MONEY
        return found.toList()
    }

    private fun riskOf(patterns: List<Pattern>, text: String): Risk {
        val severe = Pattern.SAFE_ACCOUNT in patterns || Pattern.CODE_REQUEST in patterns
        val changedNumberWithMoney = Pattern.CHANGED_NUMBER in patterns && MONEY.containsMatchIn(text)
        return if (severe || changedNumberWithMoney || patterns.size >= 2) Risk.HIGH else Risk.MEDIUM
    }

    /**
     * O cerere de cod: un verb de cerere („spuneți-mi”, „introduceți”) fără negație chiar înainte,
     * urmat la câteva cuvinte de „cod / PIN / parolă”. „Nu comunica acest cod nimănui” nu e o cerere.
     */
    private fun isCodeRequest(text: String): Boolean =
        CODE_REQUEST_VERB.findAll(text).any { verb ->
            val after = text.substring(verb.range.first, minOf(text.length, verb.range.last + 1 + CODE_WINDOW))
            !negatedBefore(text, verb.range.first) && CODE.containsMatchIn(after)
        }

    /** Negație („nu”, „niciodată”) într-unul din ultimele cuvinte dinainte, în aceeași propoziție. */
    private fun negatedBefore(text: String, index: Int): Boolean {
        val clause = text.substring(maxOf(0, index - NEGATION_WINDOW), index)
            .split('.', '!', '?', ',', ';', ':')
            .last()
        return clause.split(' ')
            .map { it.trim('-', '"', '\'', '(', ')') }
            .filter { it.isNotEmpty() }
            .takeLast(NEGATION_WORDS)
            .any { NEGATION.matches(it) }
    }

    private fun headlineOf(pattern: Pattern): String = when (pattern) {
        Pattern.SAFE_ACCOUNT -> "Nu muta banii nicăieri!"
        Pattern.CODE_REQUEST -> "Nu da niciun cod!"
        Pattern.CHANGED_NUMBER -> "Atenție! Poate nu e cine pare."
        Pattern.PHISHING_LINK, Pattern.COURIER_FEE -> "Nu apăsa pe link!"
        Pattern.URGENT_MONEY -> "Nu te grăbi să trimiți bani."
        Pattern.PRIZE -> "Premiul pare prea frumos."
        else -> "Ai grijă cu acest mesaj."
    }

    private fun detailOf(pattern: Pattern): String = when (pattern) {
        Pattern.SAFE_ACCOUNT ->
            "Nicio bancă nu îți cere să muți banii într-un „cont sigur”. Așa arată o înșelătorie."
        Pattern.CODE_REQUEST ->
            "Codurile primite prin SMS sunt doar ale tale. Nimeni de la bancă nu ți le cere."
        Pattern.CHANGED_NUMBER ->
            "Cineva spune că are număr nou. Sună persoana la numărul vechi, pe care îl știi."
        Pattern.PHISHING_LINK, Pattern.COURIER_FEE ->
            "Mesajul cere o plată sau datele cardului printr-un link. Nu plăti nimic de acolo."
        Pattern.URGENT_MONEY ->
            "Mesajul te grăbește să dai bani. Întreabă întâi pe cineva de încredere."
        Pattern.PRIZE ->
            "Nu plăti nimic și nu da date personale ca să primești un premiu."
        else -> "Întreabă pe cineva de încredere înainte să faci ceva."
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
