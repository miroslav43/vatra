package ro.vatra.guard

import android.app.usage.UsageEvents

/**
 * Ce aplicații sunt în față, refăcut din evenimentele telefonului. Același cod numără minutele ([AppUsageReader]) și
 * găsește jocul oprit ([AppGate]), ca amândouă să vadă la fel.
 *
 * O aplicație e în față cât are măcar o fereastră RESUMED; la ecran împărțit pot fi două deodată. O fereastră PAUSED,
 * dar încă neoprită (STOPPED), se vede: e „imagine în imagine” sau cealaltă jumătate a ecranului.
 *
 * [onLeft] primește fiecare bucată de timp petrecută în față, în milisecunde pe ceasul telefonului.
 */
internal class FrontApps(private val onLeft: (packageName: String, from: Long, to: Long) -> Unit = { _, _, _ -> }) {

    private class Front(val since: Long) {
        /** Ferestrele RESUMED. Valoarea: ora unui STOPPED venit fără PAUSED (vezi [onStopped]), altfel null. */
        val windows = HashMap<String, Long?>()
    }

    private val front = HashMap<String, Front>()
    private val behind = HashMap<String, MutableSet<String>>()
    private var lastAt = 0L

    val resumed: Set<String> get() = front.keys
    val visible: Set<String> get() = front.keys + behind.keys

    fun onEvent(event: UsageEvents.Event) {
        val at = event.timeStamp
        closeAfterSilence(at)
        val name = event.packageName.orEmpty()
        val window = event.className.orEmpty()
        when (event.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> onResumed(name, window, at)
            UsageEvents.Event.ACTIVITY_PAUSED -> onPaused(name, window, at)
            UsageEvents.Event.ACTIVITY_STOPPED -> onStopped(name, window, at)
            // La aprinderea ecranului, aplicația din față primește din nou RESUMED.
            UsageEvents.Event.SCREEN_NON_INTERACTIVE,
            UsageEvents.Event.KEYGUARD_SHOWN,
            UsageEvents.Event.DEVICE_SHUTDOWN,
            -> clear(at)
            // Telefonul s-a stins fără să apuce să spună: ce era deschis s-a oprit la ultimul eveniment știut.
            UsageEvents.Event.DEVICE_STARTUP -> clear(lastAt)
        }
        lastAt = at
    }

    /** Închide ce e încă în față la [now]. */
    fun finish(now: Long) {
        closeAfterSilence(now)
        clear(now)
    }

    /**
     * Ore întregi fără niciun eveniment, cu o aplicație în față: ceasul a fost mutat sau telefonul s-a închis brusc.
     * Timpul acela nu se pune pe seama nimănui.
     */
    private fun closeAfterSilence(at: Long) {
        if (at - lastAt > MAX_SILENCE_MS) clear(lastAt)
    }

    private fun onResumed(name: String, window: String, at: Long) {
        front.getOrPut(name) { Front(at) }.windows[window] = null
        forgetBehind(name, window)
        // Acum apare altceva, deci o fereastră cu STOPPED fără PAUSED chiar s-a închis atunci.
        front.entries.toList().forEach { (other, app) ->
            val closedAt = app.windows.values.filterNotNull().maxOrNull() ?: return@forEach
            app.windows.values.removeAll { it != null }
            if (app.windows.isEmpty()) leave(other, closedAt)
        }
    }

    private fun onPaused(name: String, window: String, at: Long) {
        val app = front[name]?.takeIf { window in it.windows } ?: return
        app.windows.remove(window)
        behind.getOrPut(name) { HashSet() }.add(window)
        if (app.windows.isEmpty()) leave(name, at)
    }

    /**
     * STOPPED pentru o fereastră încă RESUMED înseamnă fie că aplicația a căzut, fie că s-a oprit fereastra veche, cu
     * același nume, după ce s-a deschis una nouă. Nu le putem deosebi pe loc: lămurește următorul RESUMED.
     */
    private fun onStopped(name: String, window: String, at: Long) {
        val windows = front[name]?.windows
        if (windows != null && window in windows) windows[window] = at else forgetBehind(name, window)
    }

    private fun forgetBehind(name: String, window: String) {
        val windows = behind[name] ?: return
        windows.remove(window)
        if (windows.isEmpty()) behind.remove(name)
    }

    private fun leave(name: String, at: Long) {
        val since = front.remove(name)?.since ?: return
        if (at > since) onLeft(name, since, at)
    }

    private fun clear(at: Long) {
        front.keys.toList().forEach { leave(it, at) }
        behind.clear()
    }

    private companion object {
        const val MAX_SILENCE_MS = 6 * 60 * 60 * 1000L
    }
}
