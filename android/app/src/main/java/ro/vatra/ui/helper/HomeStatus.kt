package ro.vatra.ui.helper

import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.Urgency
import ro.vatra.ui.theme.HearthState

/** Ce spune ecranul „Acasă” dintr-o privire: propoziția de peste foc și starea focului. */
data class HomeStatus(val sentence: String, val detail: String, val hearth: HearthState)

internal const val CALM_DETAIL = "Focul mocnește. Te anunțăm când cineva are nevoie de tine."

/**
 * Doar cererile deschise schimbă propoziția și focul (aceleași reguli ca pe web, backend/app/web/inbox.js).
 * Despre adulți nu se spune nimic altceva (principiul 5).
 */
fun homeStatus(inbox: List<InboxItem>): HomeStatus {
    val open = inbox.filter { it.isOpenRequest }
    val count = open.size
    val sentence = when {
        count == 0 -> "Nicio cerere de ajutor"
        count == 1 -> "${open.first().subjectName} te cheamă"
        count == 2 -> "Două cereri așteaptă"
        count < 20 -> "$count cereri așteaptă"
        else -> "$count de cereri așteaptă"
    }
    val detail = when (count) {
        0 -> CALM_DETAIL
        1 -> "Cererea e mai jos."
        else -> "Cererile sunt mai jos."
    }
    val hearth = when {
        open.any { it.urgency == Urgency.HIGH } -> HearthState.URGENT
        count > 0 -> HearthState.ATTENTION
        else -> HearthState.CALM
    }
    return HomeStatus(sentence, detail, hearth)
}
