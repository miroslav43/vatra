package ro.vatra.sensors.share

import java.util.Locale

/**
 * Formele românești ale numelui unui om de sprijin, pentru textele bunicii:
 * „Cere părerea lui Andrei” / „Cere părerea Ioanei”, „L-am anunțat pe Andrei” / „Am anunțat-o pe Ioana”.
 *
 * Genul se ghicește din primul cuvânt al numelui: prenumele feminine se termină de obicei în „a”,
 * cu câteva excepții masculine cunoscute. Dacă nu știm numele, textele rămân neutre.
 */
object RomanianNames {

    private val MASCULINE_ENDING_IN_A = setOf(
        "luca", "mihnea", "toma", "horia", "mircea", "sava", "costea", "nicola", "matia", "ilia",
        "tata",
    )

    /**
     * Numele care încep cu un cuvânt de rudenie („Bunica Maria”, „Bunicul Ion”, „Tata”) se declină
     * prin acel cuvânt: „bunicii Maria”, „bunicului Ion”, „tatălui”; restul numelui rămâne neschimbat.
     */
    private val KINSHIP_GENITIVE = mapOf(
        "bunica" to "bunicii", "buni" to "lui buni", "mama" to "mamei", "mamaia" to "mamaiei",
        "mătușa" to "mătușii", "matusa" to "matusii", "sora" to "surorii", "fiica" to "fiicei",
        "nepoata" to "nepoatei", "tanti" to "lui tanti", "bunicul" to "bunicului", "tata" to "tatălui",
        "tataie" to "lui tataie", "fratele" to "fratelui", "unchiul" to "unchiului", "nepotul" to "nepotului",
        "fiul" to "fiului",
    )

    fun isFeminine(name: String): Boolean {
        val first = firstWord(name).lowercase(Locale.ROOT)
        if (first in FEMININE_KINSHIP) return true
        return first.endsWith("a") && first !in MASCULINE_ENDING_IN_A
    }

    /** „lui Andrei”, „Ioanei”, „Monicăi”; pentru nume gol: „cuiva din familie”. */
    fun genitive(name: String?): String {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return "cuiva din familie"
        val first = firstWord(clean)
        val rest = clean.removePrefix(first)
        KINSHIP_GENITIVE[first.lowercase(Locale.ROOT)]?.let { return it + rest }
        if (!isFeminine(clean)) return "lui $clean"
        val stem = first.dropLast(1)
        val ending = if (stem.endsWith("c") || stem.endsWith("g")) "ăi" else "ei"
        return stem + ending + rest
    }

    /** „L-am anunțat pe Andrei.” / „Am anunțat-o pe Ioana.” / „Am anunțat familia.” */
    fun notified(name: String?): String {
        val clean = name?.trim().orEmpty()
        return when {
            clean.isEmpty() -> "Am anunțat familia."
            isFeminine(clean) -> "Am anunțat-o pe $clean."
            else -> "L-am anunțat pe $clean."
        }
    }

    /** Butonul omului de sprijin: „Sun-o acum” / „Sună-l acum” (ca pe pagina web); nume gol: „Sună acum”. */
    fun callNow(name: String?): String {
        val clean = name?.trim().orEmpty()
        return when {
            clean.isEmpty() -> "Sună acum"
            isFeminine(clean) -> "Sun-o acum"
            else -> "Sună-l acum"
        }
    }

    /** Sugestia Legăturii: „Vrei să-l suni pe Andrei?” / „Vrei s-o suni pe Ioana?”. */
    fun wantToCall(name: String?): String {
        val clean = name?.trim().orEmpty()
        return when {
            clean.isEmpty() -> "Vrei să suni pe cineva din familie?"
            isFeminine(clean) -> "Vrei s-o suni pe $clean?"
            else -> "Vrei să-l suni pe $clean?"
        }
    }

    /** „Anunță-l că vrei să vorbiți” / „Anunț-o că vrei să vorbiți”. */
    fun letKnowYouWantToTalk(name: String?): String {
        val clean = name?.trim().orEmpty()
        return when {
            clean.isEmpty() -> "Anunță că vrei să vorbiți"
            isFeminine(clean) -> "Anunț-o că vrei să vorbiți"
            else -> "Anunță-l că vrei să vorbiți"
        }
    }

    /** „Am anunțat-o pe Ioana că vrei să vorbiți.” / „L-am anunțat pe Andrei că vrei să vorbiți.” */
    fun notifiedWantToTalk(name: String?): String = notified(name).removeSuffix(".") + " că vrei să vorbiți."

    /** Titlul ecranului bunicii sau al bunicului: „Ești protejată” / „Ești protejat”. */
    fun youAreProtected(name: String): String = if (isFeminine(name)) "Ești protejată" else "Ești protejat"

    private val FEMININE_KINSHIP = setOf(
        "bunica", "buni", "mama", "mamaia", "mătușa", "matusa", "sora", "fiica", "nepoata", "tanti",
    )

    private fun firstWord(name: String): String = name.trim().substringBefore(' ')
}
