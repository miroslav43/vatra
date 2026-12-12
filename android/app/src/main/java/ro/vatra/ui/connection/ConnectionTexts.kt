package ro.vatra.ui.connection

import ro.vatra.core.model.InboxItem
import ro.vatra.sensors.share.RomanianNames

/*
 * Textele coloanei „Țintă”, aceleași ca pe pagina web (backend/app/web/texts.js). Șabloane fixe din
 * aplicație: serverul trimite doar numele și numerele, niciodată textul.
 */

private const val WEEK_DAYS = 7
private const val TWENTY = 20
private const val HUNDRED = 100

/** Sugestia Legăturii: „N-ați mai vorbit de ceva vreme. Vrei să-l suni pe Andrei?”. */
fun suggestionText(candidateName: String): String =
    "N-ați mai vorbit de ceva vreme. ${RomanianNames.wantToCall(candidateName)}"

/** PROPOSAL: „Bunica Maria ar vrea să vorbiți”. */
fun proposalHeadline(subjectName: String): String = "$subjectName ar vrea să vorbiți"

/** ALL_GOOD: „Săptămâna Mariei: 3 mesaje verificate, nicio avertizare, nicio cerere de ajutor”. */
fun allGoodText(item: InboxItem): String {
    val days = item.periodDays ?: WEEK_DAYS
    val owner = RomanianNames.genitive(item.subjectName)
    val period = when (days) {
        WEEK_DAYS -> "Săptămâna $owner"
        1 -> "Ziua $owner"
        else -> "Ultimele $days zile ale $owner"
    }
    val parts = listOf(
        counted(item.messagesChecked ?: 0, "niciun mesaj verificat", "un mesaj verificat", "mesaje verificate"),
        counted(item.warnings ?: 0, "nicio avertizare", "o avertizare", "avertizări"),
        counted(item.helpRequests ?: 0, "nicio cerere de ajutor", "o cerere de ajutor", "cereri de ajutor"),
    )
    return "$period: ${parts.joinToString(", ")}"
}

/** 0 → „nicio…”, 1 → „o…”, 2–19 → „3 …”, 20 și peste (fără 101–119…) → „20 de …”. */
private fun counted(value: Int, none: String, one: String, many: String): String {
    val lastTwo = value % HUNDRED
    return when {
        value == 0 -> none
        value == 1 -> one
        lastTwo == 0 || lastTwo >= TWENTY -> "$value de $many"
        else -> "$value $many"
    }
}
