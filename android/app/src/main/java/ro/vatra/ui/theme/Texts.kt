package ro.vatra.ui.theme

import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Situation
import ro.vatra.core.model.Urgency
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/*
 * Textele în română pentru valorile din contract. Un singur loc, folosit de inbox, cerere, jurnal și
 * consimțăminte. Niciun text de aici nu conține date despre om: doar etichete pentru enumerări.
 */

private val RO: Locale = Locale.forLanguageTag("ro-RO")
private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", RO)
private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM, HH:mm", RO)

/** Numele tipului de semnal: „Cerere de ajutor”, „Ajutor acum”, „Starea scutului”, „Rezumat săptămânal”. */
fun signalTypeLabel(type: SignalType): String = when (type) {
    SignalType.HELP_REQUEST -> "Cerere de ajutor"
    SignalType.HELP_NOW -> "Ajutor acum"
    SignalType.SHIELD_STATUS -> "Starea scutului"
    SignalType.PROPOSAL -> "Propunere: hai să vorbim"
    SignalType.ALL_GOOD -> "Rezumat săptămânal"
}

/** Situația, așa cum o citește omul de sprijin (fără conținut: doar categoria din catalog). */
fun situationText(situation: Situation?): String = when (situation) {
    Situation.POSSIBLE_BANK_FRAUD -> "posibilă fraudă bancară"
    Situation.POSSIBLE_IMPERSONATION -> "cineva se dă drept altcineva"
    Situation.SUSPICIOUS_MESSAGE -> "un mesaj suspect"
    Situation.ASKED_FOR_OPINION -> "vrea părerea ta despre un mesaj"
    Situation.URGENT, null -> "a apăsat Ajutor acum"
}

/**
 * Titlul unei cereri: „Bunica Maria are nevoie de ajutor: posibilă fraudă bancară” sau, pentru
 * HELP_NOW și URGENT, „Bunica Maria a apăsat Ajutor acum”.
 */
fun helpHeadline(subjectName: String, kind: SignalType, situation: Situation?): String {
    val pressedHelpNow = kind == SignalType.HELP_NOW || situation == null || situation == Situation.URGENT
    return if (pressedHelpNow) {
        "$subjectName a apăsat Ajutor acum"
    } else {
        "$subjectName are nevoie de ajutor: ${situationText(situation)}"
    }
}

fun urgencyText(urgency: Urgency?): String? = when (urgency) {
    Urgency.HIGH -> "Urgență mare"
    Urgency.MEDIUM -> "Urgență medie"
    null -> null
}

/** Starea incidentului văzută de omul de sprijin. */
fun incidentStateText(state: IncidentState?): String? = when (state) {
    IncidentState.HELP_REQUESTED -> "Nu a preluat-o încă nimeni"
    IncidentState.ACCEPTED -> "Preluată"
    IncidentState.CLOSED -> "Închisă"
    null -> null
}

/**
 * Ora locală pentru o dată ISO-8601 de la server: „azi, 14:05”, „ieri, 09:30” sau „3 decembrie, 18:20”.
 * O dată fără fus orar e considerată UTC (așa scrie serverul).
 */
fun formatLocalTime(iso: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val instant = parseInstant(iso) ?: return "ora necunoscută"
    val local = instant.atZone(zone)
    val today = LocalDate.now(zone)
    val time = local.format(TIME_FORMAT)
    return when (local.toLocalDate()) {
        today -> "azi, $time"
        today.minusDays(1) -> "ieri, $time"
        else -> local.format(DATE_TIME_FORMAT)
    }
}

private fun parseInstant(iso: String): Instant? {
    val value = iso.trim()
    return tryParse { OffsetDateTime.parse(value).toInstant() }
        ?: tryParse { Instant.parse(value) }
        ?: tryParse { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC) }
}

private inline fun tryParse(parse: () -> Instant): Instant? = try {
    parse()
} catch (e: DateTimeParseException) {
    null
}
