package ro.vatra.sensors.share

import ro.vatra.core.model.Pattern

/** Ce s-a observat, în cuvinte simple pentru bunică. Un tipar poate da două etichete. */
object PatternLabels {

    fun of(patterns: List<Pattern>): List<String> = patterns.flatMap(::labelsFor).distinct()

    private fun labelsFor(pattern: Pattern): List<String> = when (pattern) {
        Pattern.CHANGED_NUMBER -> listOf("număr schimbat")
        Pattern.URGENT_MONEY -> listOf("urgență", "cerere de bani")
        Pattern.CODE_REQUEST -> listOf("cerere de cod")
        Pattern.PHISHING_LINK -> listOf("link suspect")
        Pattern.SAFE_ACCOUNT -> listOf("„cont sigur” pentru bani")
        Pattern.BANK_IMPERSONATION -> listOf("se dă drept bancă")
        Pattern.REMOTE_ACCESS -> listOf("cere acces la telefon")
        Pattern.RELATIVE_IN_TROUBLE -> listOf("rudă la necaz")
        Pattern.COURIER_FEE -> listOf("taxă pentru colet")
        Pattern.PRIZE -> listOf("premiu prea frumos")
        Pattern.NONE -> emptyList()
    }
}
