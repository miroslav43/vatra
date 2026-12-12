package ro.vatra.shield

import ro.vatra.core.model.Category

/** Textele scutului în română, folosite și în notificări, și în ecranele minorului. */
object ShieldTexts {

    /** Categoria pe înțeles: „jocuri de noroc”, „conținut pentru adulți”… */
    fun categoryLabel(category: Category): String = when (category) {
        Category.GAMBLING -> "jocuri de noroc"
        Category.ADULT -> "conținut pentru adulți"
        Category.DRUGS -> "droguri"
        Category.WEAPONS -> "arme"
        Category.SELF_HARM -> "autovătămare"
        Category.VIOLENCE -> "violență"
        Category.NONE -> "conținut nepotrivit"
    }

    /** Aceeași etichetă pornind de la valoarea din JSON (`Category.wire`), cum vine în rută. */
    fun categoryLabel(wire: String): String =
        Category.entries.firstOrNull { it.wire == wire }?.let(::categoryLabel) ?: categoryLabel(Category.NONE)

    /** „Azi nu am blocat niciun site.” / „Azi am blocat un site.” / „Azi am blocat 3 site-uri.” */
    fun blockedToday(count: Int): String = when {
        count <= 0 -> "Azi nu am blocat niciun site."
        count == 1 -> "Azi am blocat un site."
        else -> "Azi am blocat ${countWithNoun(count)}."
    }

    /** Pluralul românesc: 2–19 „site-uri”, de la 20 „de site-uri” (cu excepția celor terminate în 01–19). */
    private fun countWithNoun(count: Int): String {
        val lastTwo = count % 100
        val needsDe = count >= 20 && (lastTwo == 0 || lastTwo >= 20)
        return if (needsDe) "$count de site-uri" else "$count site-uri"
    }
}
