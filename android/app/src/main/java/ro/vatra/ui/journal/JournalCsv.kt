package ro.vatra.ui.journal

import ro.vatra.core.db.JournalEntryEntity
import ro.vatra.core.model.GateDecision
import ro.vatra.ui.theme.signalTypeLabel
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/*
 * Jurnalul ca CSV, din copia de pe telefon (Room), când serverul nu se poate întreba. Aceleași
 * coloane, etichete și reguli ca `GET /me/journal/export` (backend/app/family/journal_export.py):
 * UTF-8 cu BOM, separator „;”, rânduri CRLF, cele mai vechi primele. Fiecare celulă stă între
 * ghilimele; caracterele de control devin spații, ghilimelele drepte din conținut devin ”, iar un
 * = + - @ de la începutul celulei sau de după orice „,”, „;”, spațiu, ghilimele ori apostrof din ea
 * primește un apostrof în față, ca nicio bucată să nu devină formulă.
 */
object JournalCsv {
    private const val BOM = "\uFEFF"
    private const val DELIMITER = ";"
    private const val LINE_END = "\r\n"
    private const val NO_RECIPIENT = "nimeni"
    private val CONTROL_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
    private val FORMULA_START = Regex("(^|[,;\\s\\u00A0\"'”“])([=+\\-@])")
    private const val STRAIGHT_QUOTE = "\""
    private const val TYPOGRAPHIC_QUOTE = "”"
    private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun build(entries: List<JournalEntryEntity>, zone: ZoneId = ZoneId.systemDefault()): ByteArray {
        val header = listOf(
            "Data și ora (${zone.id})",
            "Semnalul",
            "Destinatarul",
            "Câmpurile trimise",
            "Versiunea acordului",
            "Decizia",
            "Motivul",
        )
        val rows = entries.sortedWith(compareBy({ instantOf(it.createdAt) }, { it.id })).map { row(it, zone) }
        val text = (listOf(header) + rows).joinToString(separator = "") { line(it) + LINE_END }
        return (BOM + text).toByteArray(Charsets.UTF_8)
    }

    private fun row(entry: JournalEntryEntity, zone: ZoneId): List<String> = listOf(
        instantOf(entry.createdAt)?.atZone(zone)?.format(DATE_TIME) ?: entry.createdAt,
        signalTypeLabel(entry.signalType),
        entry.recipientName ?: NO_RECIPIENT,
        entry.fields.joinToString(", ") { fieldLabel(it) },
        entry.grantVersion?.toString().orEmpty(),
        if (entry.decision == GateDecision.ALLOW) "Trimis" else "Respins",
        if (entry.decision == GateDecision.REJECT) rejectionReasonText(entry.reason) else "",
    )

    private fun line(cells: List<String>): String = cells.joinToString(DELIMITER) { quote(safe(it)) }

    /** Ca `safe_cell` pe server: apostroful din fața formulei face din bucată text simplu. */
    fun safe(value: String): String = value.replace(CONTROL_CHARS, " ")
        .replace(STRAIGHT_QUOTE, TYPOGRAPHIC_QUOTE)
        .replace(FORMULA_START, "\$1'\$2")

    /** Mereu între ghilimele, cu ghilimelele din interior dublate (`csv.QUOTE_ALL` pe server). */
    private fun quote(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

    private fun instantOf(iso: String): Instant? = try {
        OffsetDateTime.parse(iso.trim()).toInstant()
    } catch (e: DateTimeParseException) {
        try {
            Instant.parse(iso.trim())
        } catch (e2: DateTimeParseException) {
            null
        }
    }
}
