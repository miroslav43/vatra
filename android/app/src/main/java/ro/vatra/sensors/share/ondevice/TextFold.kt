package ro.vatra.sensors.share.ondevice

import java.text.Normalizer

/**
 * Normalizarea textului, exact ca `rules._fold_with_index` de pe server: litere mici, fără diacritice
 * (NFKD, apoi fără semnele combinante), apostrofurile și cratimele tipografice unificate, spațiile
 * comprimate într-unul singur. Se lucrează pe puncte de cod (emoji = un caracter, ca în Python).
 *
 * [isCombining] spune dacă un punct de cod are clasa de combinare diferită de 0 (`unicodedata.combining`);
 * pe telefon vine din ICU (vezi [OnDeviceAnalyzer]).
 */
internal class TextFold(
    private val charMap: Map<Int, Int>,
    private val whitespace: Set<Int>,
    private val isCombining: (Int) -> Boolean,
) {

    fun fold(text: String): String {
        val out = StringBuilder(text.length)
        var pendingSpace = false
        var i = 0
        while (i < text.length) {
            val raw = text.codePointAt(i)
            i += Character.charCount(raw)
            val cp = charMap[raw] ?: raw
            if (cp in whitespace) {
                pendingSpace = true
                continue
            }
            if (pendingSpace && out.isNotEmpty()) out.append(' ')
            pendingSpace = false
            appendFolded(cp, out)
        }
        return out.toString()
    }

    /** Cuvintele unui text, ca `str.split()` din Python (spațiile din [whitespace], fără bucăți goale). */
    fun words(text: String): List<String> {
        val words = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp in whitespace) {
                if (current.isNotEmpty()) words += current.toString()
                current.setLength(0)
            } else {
                current.appendCodePoint(cp)
            }
        }
        if (current.isNotEmpty()) words += current.toString()
        return words
    }

    private fun appendFolded(cp: Int, out: StringBuilder) {
        if (cp < ASCII_LIMIT) {
            out.append(Character.toLowerCase(cp.toChar()))
            return
        }
        val decomposed = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFKD)
        decomposed.codePoints().forEach { part ->
            String(Character.toChars(part)).lowercase().codePoints().forEach { low ->
                if (!isCombining(low)) out.appendCodePoint(low)
            }
        }
    }

    companion object {
        private const val ASCII_LIMIT = 0x80

        /**
         * Indicele aflat la [count] puncte de cod de [index] (negativ = înapoi), oprit la marginile
         * textului. Fereastra de urgență din Python se numără în puncte de cod, nu în unități UTF-16.
         */
        fun shift(text: String, index: Int, count: Int): Int {
            var position = index
            var left = kotlin.math.abs(count)
            while (left > 0) {
                position = if (count < 0) {
                    if (position <= 0) return 0
                    text.offsetByCodePoints(position, -1)
                } else {
                    if (position >= text.length) return text.length
                    text.offsetByCodePoints(position, 1)
                }
                left--
            }
            return position
        }
    }
}
