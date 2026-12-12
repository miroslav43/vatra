package ro.vatra.ui.plans

import ro.vatra.core.model.PlanAnswer
import ro.vatra.core.model.PlanKind
import ro.vatra.core.model.PlanOut
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.formatLocalTime

/*
 * Textele planurilor, scurte și pe înțelesul unei bunici. Fiecare plan e o înțelegere reciprocă:
 * fiecare dintre cei doi își citește fraza la persoana întâi, cu numele celuilalt
 * („…îl sun pe Andrei” la Maria, „…o sun pe Bunica Maria” la Andrei). Genul și genitivul vin din
 * RomanianNames, ca în restul aplicației.
 */
object PlanTexts {

    /** Numele scurt al planului, folosit în liste și în întrebare. */
    fun title(kind: PlanKind): String = when (kind) {
        PlanKind.CALL_BEFORE_PAYING -> "Un telefon înainte de bani"
        PlanKind.WEEKLY_CALL -> "Vorbim în fiecare săptămână"
        PlanKind.CHECK_TOGETHER -> "Verificăm împreună"
        PlanKind.SHIELD_TALK -> "Vorbim despre scut"
    }

    /** Angajamentul, la persoana întâi, pentru omul care citește; [partner] este celălalt. */
    fun sentence(kind: PlanKind, partner: String): String = when (kind) {
        PlanKind.CALL_BEFORE_PAYING -> "Înainte să trimit bani sau să dau un cod, ${callPronoun(partner)} $partner."
        PlanKind.WEEKLY_CALL -> "Vorbesc la telefon cu $partner o dată pe săptămână."
        PlanKind.CHECK_TOGETHER -> "Când primesc un mesaj ciudat, îl verific împreună cu $partner."
        PlanKind.SHIELD_TALK -> "Vorbesc cu $partner despre ce oprește scutul, fără să ne uităm la istoric."
    }

    /** „A ajutat planul «Un telefon înainte de bani»?” */
    fun question(kind: PlanKind): String = "A ajutat planul «${title(kind)}»?"

    /** Spus înainte de răspuns: HELPED și NOT_REALLY le vede și celălalt; „Sar peste” nu vede nimeni. */
    fun answerVisibility(partner: String): String =
        "Răspunsul tău îl vede și $partner. Dacă sari peste, nu află nimeni și nu te mai întreb."

    /** „a ajutat” / „nu prea”; SKIPPED nu se afișează niciodată. */
    fun answerLabel(answer: PlanAnswer?): String? = when (answer) {
        PlanAnswer.HELPED -> "a ajutat"
        PlanAnswer.NOT_REALLY -> "nu prea"
        PlanAnswer.SKIPPED, null -> null
    }

    /** „Tu: a ajutat · Andrei: nu prea”, sau null dacă nu e niciun răspuns de arătat. */
    fun answersLine(plan: PlanOut): String? {
        val parts = listOfNotNull(
            answerLabel(plan.myAnswer)?.let { "Tu: $it" },
            answerLabel(plan.partnerAnswer)?.let { "${plan.partner.displayName}: $it" },
        )
        return if (parts.isEmpty()) null else "A ajutat? " + parts.joinToString(" · ")
    }

    /** „Andrei îți propune un plan:” */
    fun incomingHeader(partner: String): String = "$partner îți propune un plan:"

    /** „I-ai propus lui Andrei:” / „I-ai propus Ioanei:” */
    fun outgoingHeader(partner: String): String = "I-ai propus ${RomanianNames.genitive(partner)}:"

    /** „Cu Andrei · din azi, 14:05” pentru un plan pornit. */
    fun activeSince(plan: PlanOut): String {
        val since = plan.acceptedAt?.let { " · din ${formatLocalTime(it)}" }.orEmpty()
        return "Cu ${plan.partner.displayName}$since"
    }

    /**
     * Cine a încheiat planul și când. Doar planurile pornite ajung „încheiate”: o propunere retrasă
     * sau refuzată se șterge și nu apare deloc.
     */
    fun endedLine(plan: PlanOut): String {
        val time = plan.endedAt?.let { ", ${formatLocalTime(it)}" }.orEmpty()
        return if (plan.endedByMe == true) "L-ai încheiat tu$time." else "L-a încheiat ${plan.partner.displayName}$time."
    }

    /** „îl sun pe” / „o sun pe”, după genul ghicit din nume. */
    private fun callPronoun(name: String): String =
        if (RomanianNames.isFeminine(name)) "o sun pe" else "îl sun pe"
}
