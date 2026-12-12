package ro.vatra.ui.journal

import ro.vatra.core.model.GateDecision

/*
 * Etichetele în română pentru jurnal: numele câmpurilor trimise (nu valorile lor) și motivele de
 * respingere ale porții (gate/evaluate.py, WP-A2).
 */

/** Câmpurile care spun ce a aflat destinatarul. */
private val MAIN_FIELD_LABELS = mapOf(
    "type" to "tipul",
    "situation" to "situația",
    "urgency" to "urgența",
    "active" to "dacă scutul e pornit",
    "kind" to "propunerea (de exemplu „hai să vorbim”)",
    "period_days" to "câte zile cuprinde rezumatul",
    "messages_checked" to "câte mesaje ai verificat",
    "warnings" to "câte avertizări ai primit",
    "help_requests" to "câte cereri de ajutor ai trimis",
)

/** Câmpurile tehnice: coduri și ore, fără informație despre om. */
private val TECHNICAL_FIELD_LABELS = mapOf(
    "signal_id" to "codul semnalului",
    "subject_id" to "codul tău",
    "grant_id" to "codul acordului",
    "grant_version" to "versiunea acordului",
    "created_at" to "ora",
)

private val REJECTION_REASONS = mapOf(
    "NO_CONSENT" to "fără acordul tău",
    "EXPIRED" to "acordul tău a expirat",
    "REVOKED" to "ai oprit acest semnal",
    "EXTRA_FIELD" to "conținea date nepermise",
    "MISSING_FIELD" to "îi lipseau date",
    "BAD_SITUATION" to "situația nu era din listă",
    "NOT_AUTO_SEND" to "nu ai ales trimiterea automată",
    "UNKNOWN_TYPE" to "tip de semnal necunoscut",
    "NO_RECIPIENT" to "nu era nimeni care să-l primească",
    "BAD_VALUE" to "o valoare nu era corectă",
    "DUPLICATE_SIGNAL" to "codul semnalului era folosit deja",
    "MANUAL_ONLY" to "pleacă doar când apeși tu",
    "NOT_LINKED" to "nu e unul dintre oamenii tăi de sprijin",
    "MINOR_SUBJECT" to "despre copii nu pleacă rezumate",
)

/**
 * Câmpurile importante, cu etichete românești. Un câmp necunoscut (de exemplu unul respins cu
 * EXTRA_FIELD) apare cu numele lui între ghilimele, ca omul să vadă exact ce s-a încercat.
 */
fun mainFieldLabels(fields: List<String>): List<String> = fields
    .filterNot { it in TECHNICAL_FIELD_LABELS }
    .map { field -> MAIN_FIELD_LABELS[field] ?: "„$field”" }

fun technicalFieldLabels(fields: List<String>): List<String> = fields.mapNotNull { TECHNICAL_FIELD_LABELS[it] }

/** Eticheta oricărui câmp (important sau tehnic), pentru export; necunoscut → „nume”. */
fun fieldLabel(field: String): String = MAIN_FIELD_LABELS[field] ?: TECHNICAL_FIELD_LABELS[field] ?: "„$field”"

fun rejectionReasonText(reason: String?): String =
    reason?.let { REJECTION_REASONS[it.uppercase()] } ?: "motiv necunoscut"

/** „Trimis” sau „Respins: fără acordul tău”. */
fun decisionText(decision: GateDecision, reason: String?): String = when (decision) {
    GateDecision.ALLOW -> "Trimis"
    GateDecision.REJECT -> "Respins: ${rejectionReasonText(reason)}"
}
