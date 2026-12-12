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
    )

    fun isFeminine(name: String): Boolean {
        val first = firstWord(name).lowercase(Locale.ROOT)
        return first.endsWith("a") && first !in MASCULINE_ENDING_IN_A
    }

    /** „lui Andrei”, „Ioanei”, „Monicăi”; pentru nume gol: „cuiva din familie”. */
    fun genitive(name: String?): String {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return "cuiva din familie"
        if (!isFeminine(clean)) return "lui $clean"
        val first = firstWord(clean)
        val rest = clean.removePrefix(first)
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

    private fun firstWord(name: String): String = name.trim().substringBefore(' ')
}
