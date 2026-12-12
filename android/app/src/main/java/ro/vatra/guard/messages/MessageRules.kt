package ro.vatra.guard.messages

import ro.vatra.core.model.MessageSign
import java.text.Normalizer
import java.util.EnumSet

/**
 * Regulile de pe telefon: ce mesaj merită verificat de model. Fără Android, fără rețea, fără memorie proprie.
 *
 * Cele mai multe mesaje nu pleacă niciodată de pe telefon: pleacă doar cele în care regulile de aici recunosc ceva.
 * Regulile nu acuză pe nimeni; un mesaj ales greșit se oprește la model și nu află nimeni de el.
 */
internal object MessageRules {

    private val MARKS = Regex("\\p{M}+")
    private val INVISIBLE = Regex("\\p{Cf}+")               // spații de lățime zero puse ca să ascundă un cuvânt
    private val NOT_WORD = Regex("[^a-z0-9]+")
    private val LONG_RUN = Regex("([a-z])\\1{2,}")          // „trimiteee” → „trimitee”
    private val ANY_RUN = Regex("([a-z])\\1+")              // „pozaa” → „poza”
    private val DIGIT_INSIDE = Regex("(?<=[a-z])[0134](?=[a-z])")     // „p0za”, „nud3s”
    private val GLUED = Regex("\\b(trimite|arata|spune|fa|zi|da|scrie|adu|baga)(mi)\\b")     // „trimitemi”, „dami”
    private val NEGATION = Regex("\\b(don|can|won|didn|doesn|isn) t\\b")

    private val DIGITS = mapOf("0" to "o", "1" to "i", "3" to "e", "4" to "a")

    /** Prescurtările obișnuite din mesaje. Doar cele cu un singur înțeles. */
    private val SHORT = mapOf(
        "dak" to "daca", "daka" to "daca", "dk" to "daca", "k" to "ca", "pt" to "pentru", "ptr" to "pentru", "shi" to "si",
        "nimenea" to "nimeni", "fb" to "facebook", "wapp" to "whatsapp", "wp" to "whatsapp", "ig" to "insta",
        "tg" to "telegram", "u" to "you", "ur" to "your", "r" to "are", "urself" to "yourself", "youre" to "you are",
        "wanna" to "want to", "pls" to "te rog", "plz" to "te rog",
    )

    /** Perechile de indicii care, împreună, merită o verificare: „trimite o poză” și „o văd doar eu”. */
    private val PAIRS: List<Triple<MessageHint, Set<MessageHint>, MessageSign>> = listOf(
        Triple(
            MessageHint.PICTURE,
            setOf(MessageHint.PRIVATE, MessageHint.CLOSE, MessageHint.GIFT, MessageHint.MOVE),
            MessageSign.PHOTOS,
        ),
        Triple(MessageHint.MEET, setOf(MessageHint.PRIVATE, MessageHint.CLOSE), MessageSign.MEETING),
        Triple(MessageHint.GIFT, setOf(MessageHint.MOVE), MessageSign.MONEY),
    )

    /**
     * Semnele din [message], cel mai nou mesaj al unui om. [before]: ce a mai scris el înainte, cel mai nou la final.
     * Un semn care era deja în mesajele dinainte nu se mai dă o dată: altfel fiecare „hei” de după ar fi suspect.
     */
    fun signs(message: String, before: List<String> = emptyList()): Set<MessageSign> {
        val found = EnumSet.noneOf(MessageSign::class.java)
        found += direct(message)
        before.lastOrNull()?.let { previous ->
            // Aceeași propoziție, scrisă în două mesaje: „trimite o poza” și, imediat, „cu tine”.
            found += direct("$previous $message") - direct(previous)
        }
        val here = hints(message)
        if (here.isNotEmpty()) {
            val known = before.flatMapTo(EnumSet.noneOf(MessageHint::class.java), ::hints)
            PAIRS.forEach { (main, others, sign) ->
                val now = main in here && others.any { it in here || it in known }
                val earlier = main in known && others.any { it in here }
                if (now || earlier) found += sign
            }
        }
        return found
    }

    /** Textul cu litere mici, fără diacritice și fără semne, în cele două forme în care se caută. */
    fun normalize(text: String): List<String> {
        val plain = MARKS.replace(Normalizer.normalize(INVISIBLE.replace(text, ""), Normalizer.Form.NFKD), "").lowercase()
        val letters = DIGIT_INSIDE.replace(plain) { DIGITS.getValue(it.value) }
        val words = NOT_WORD.replace(letters, " ").trim()
        // Cu literele duble păstrate („copii”, „tell”) și cu ele strânse („pozaa”, „nuu”).
        return listOf(LONG_RUN.replace(words, "$1$1"), ANY_RUN.replace(words, "$1")).map(::expand).distinct()
    }

    private fun expand(words: String): String {
        val full = words.split(' ').joinToString(" ") { SHORT[it] ?: it }
        return NEGATION.replace(GLUED.replace(full, "$1 $2"), "$1t")
    }

    private fun direct(text: String): Set<MessageSign> {
        val found = EnumSet.noneOf(MessageSign::class.java)
        normalize(text).forEach { form ->
            DIRECT.forEach { (sign, pattern) -> if (pattern.containsMatchIn(form)) found += sign }
            if (LIGHT_THREATS.containsMatchIn(form) && !GAME.containsMatchIn(form)) found += MessageSign.THREAT
        }
        return found
    }

    private fun hints(text: String): Set<MessageHint> {
        val found = EnumSet.noneOf(MessageHint::class.java)
        normalize(text).forEach { form ->
            HINTS.forEach { (hint, pattern) -> if (pattern.containsMatchIn(form)) found += hint }
        }
        return found
    }
}
