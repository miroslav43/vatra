package ro.vatra.ui.availability

import ro.vatra.core.model.CLOCK_REGEX
import ro.vatra.core.model.HelperRef
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * „Când pot fi anunțat”: lista scurtă de fusuri orare și textele mici calculate din răspunsul
 * serverului (nota de lângă un om de sprijin). Aceeași listă ca pagina web (app/web/availability.js).
 */

data class ZoneOption(val id: String, val label: String)

/** Fusurile uzuale pentru o familie din România cu oameni plecați; ordinea e cea din listă. */
val COMMON_ZONES: List<ZoneOption> = listOf(
    ZoneOption("Europe/Bucharest", "București"),
    ZoneOption("Europe/London", "Londra"),
    ZoneOption("Europe/Madrid", "Madrid"),
    ZoneOption("Europe/Rome", "Roma"),
    ZoneOption("Europe/Berlin", "Berlin"),
    ZoneOption("Europe/Paris", "Paris"),
    ZoneOption("Europe/Dublin", "Dublin"),
    ZoneOption("America/New_York", "New York"),
    ZoneOption("America/Toronto", "Toronto"),
    ZoneOption("America/Chicago", "Chicago"),
)

val DEFAULT_QUIET_FROM: LocalTime = LocalTime.of(22, 0)
val DEFAULT_QUIET_TO: LocalTime = LocalTime.of(8, 0)
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private const val MINUTES_PER_DAY = 24 * 60
private const val SAME_TIME_TOLERANCE_MIN = 5
private const val NIGHT_FROM_HOUR = 22
private const val NIGHT_TO_HOUR = 7

/** Fusul telefonului, ca nume IANA (ex. „Europe/Bucharest”). */
fun phoneZoneId(): String = ZoneId.systemDefault().id

/**
 * Opțiunile afișate: fusul telefonului (dacă nu e deja în listă, primul, „Al telefonului”), lista
 * scurtă și, la final, fusul salvat pe server dacă nu e niciunul dintre acestea.
 */
fun zoneOptions(phoneZone: String, saved: String?): List<ZoneOption> {
    val common = COMMON_ZONES.map { option ->
        if (option.id == phoneZone) option.copy(label = "${option.label} (al telefonului)") else option
    }
    val phone = if (COMMON_ZONES.none { it.id == phoneZone }) listOf(ZoneOption(phoneZone, "Al telefonului ($phoneZone)")) else emptyList()
    val extra = if (saved != null && (phone + common).none { it.id == saved }) listOf(ZoneOption(saved, saved)) else emptyList()
    return phone + common + extra
}

fun clockText(time: LocalTime): String = time.format(CLOCK)

fun parseClock(value: String?): LocalTime? =
    value?.takeIf { CLOCK_REGEX.matches(it) }?.let { LocalTime.parse(it, CLOCK) }

/**
 * Nota discretă de lângă un om de sprijin, din `local_time` și `quiet_now`:
 * „Acum e noapte la Ioana (03:10)”, „Ioana are acum ore de liniște (14:10)” sau, dacă ora la el e
 * alta decât pe acest telefon, „La Ioana e acum 15:10”. Null dacă nu e nimic de spus.
 */
fun helperTimeNote(helper: HelperRef, phoneNow: LocalTime = LocalTime.now()): String? {
    val remote = parseClock(helper.localTime) ?: return null
    val name = helper.displayName
    val time = clockText(remote)
    if (helper.quietNow == true) {
        val night = remote.hour >= NIGHT_FROM_HOUR || remote.hour < NIGHT_TO_HOUR
        return if (night) "Acum e noapte la $name ($time)" else "$name are acum ore de liniște ($time)"
    }
    val diff = Math.floorMod(minutesOf(remote) - minutesOf(phoneNow), MINUTES_PER_DAY)
    val sameTime = diff <= SAME_TIME_TOLERANCE_MIN || diff >= MINUTES_PER_DAY - SAME_TIME_TOLERANCE_MIN
    return if (sameTime) null else "La $name e acum $time"
}

private fun minutesOf(time: LocalTime): Int = time.hour * 60 + time.minute
