package ro.vatra.guard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import ro.vatra.core.model.AppUsage
import ro.vatra.core.model.AppUsageDay
import ro.vatra.core.model.MAX_REPORTED_APPS
import ro.vatra.core.model.MAX_USAGE_DAYS
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Cât a stat fiecare aplicație în față, pe zile, din evenimentele telefonului. Totalurile gata făcute de Android
 * (`queryUsageStats`) nu se potrivesc cu ziua de pe ceas și nu spun ce a fost noaptea, de aceea se numără aici.
 *
 * Nu spune nimic despre ce s-a făcut în aplicație. Fără accesul dat din setări, lista e goală.
 */
internal object AppUsageReader {
    private const val TAG = "VatraGuard"
    private const val DAY_SECONDS = 24 * 60 * 60
    private const val MORNING_HOUR = 5
    private const val EVENING_HOUR = 22

    /** Citim și puțin dinainte: o aplicație deschisă înainte de miezul nopții se numără și după. */
    private const val LOOKBACK_MS = 6 * 60 * 60 * 1000L

    /** Azi și cel mult două zile înainte, doar pentru aplicațiile din [reported]. Zilele fără nimic lipsesc. */
    fun read(context: Context, reported: Set<String>): List<AppUsageDay> {
        if (!GuardPermissions.usage(context)) return emptyList()
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val counted = reported - ProtectedApps.notCounted(context)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = List(MAX_USAGE_DAYS) { Day(today.minusDays(it.toLong()), zone) }
        val front = FrontApps { name, from, to -> if (name in counted) days.forEach { it.add(name, from, to) } }
        return try {
            val events = manager.queryEvents(days.last().start - LOOKBACK_MS, now) ?: return emptyList()
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                front.onEvent(event)
            }
            front.finish(now)
            days.mapNotNull { it.toReport() }
        } catch (e: SecurityException) {
            Log.w(TAG, "Minutele nu pot fi citite (${e.javaClass.simpleName})")
            emptyList()
        }
    }

    /** O zi de pe telefon, cu orele târzii ei: de la miezul nopții la 05:00 și de la 22:00 la miezul nopții. */
    private class Day(private val date: LocalDate, zone: ZoneId) {

        /** Milisecunde în față: în toată ziua și în orele târzii. */
        private class Time(var all: Long = 0, var late: Long = 0)

        val start = date.atStartOfDay(zone).millis()
        private val end = date.plusDays(1).atStartOfDay(zone).millis()
        private val morning = date.atTime(MORNING_HOUR, 0).atZone(zone).millis()
        private val evening = date.atTime(EVENING_HOUR, 0).atZone(zone).millis()
        private val times = HashMap<String, Time>()

        fun add(name: String, from: Long, to: Long) {
            val inDay = overlap(from, to, start, end)
            if (inDay <= 0L) return
            val time = times.getOrPut(name) { Time() }
            time.all += inDay
            time.late += overlap(from, to, start, morning) + overlap(from, to, evening, end)
        }

        /** null pentru o zi goală sau una fără rost (peste 24 de ore): de obicei, ceasul a fost mutat. */
        fun toReport(): AppUsageDay? {
            val apps = times
                .map { (name, time) -> AppUsage(name, seconds(time.all), seconds(time.late)) }
                .filter { it.seconds > 0 }
            if (apps.any { it.seconds > DAY_SECONDS || it.lateSeconds > it.seconds }) {
                Log.w(TAG, "O zi cu minute fără rost; nu se trimite")
                return null
            }
            if (apps.isEmpty()) return null
            return AppUsageDay(date.toString(), apps.sortedByDescending { it.seconds }.take(MAX_REPORTED_APPS))
        }

        private fun ZonedDateTime.millis(): Long = toInstant().toEpochMilli()

        private fun seconds(millis: Long): Int = (millis / 1000).toInt()

        private fun overlap(from: Long, to: Long, start: Long, end: Long): Long =
            (minOf(to, end) - maxOf(from, start)).coerceAtLeast(0L)
    }
}
