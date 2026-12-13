package ro.vatra.guard.search

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ce caută copilul în Chrome, doar pe telefonul lui și doar cât [ChromeSearch.mayRead] (WP-K2).
 *
 * Citește bara de adresă și, pe o pagină de rezultate Google, titlul paginii. Restul paginii nu se citește, iar cât omul
 * scrie în bară nu se citește nici ea: contează doar ce a căutat, nu ce a început să scrie. Căutările nu se loghează.
 */
class ChromeSearchService : AccessibilityService() {

    private var scope: CoroutineScope? = null

    /** Cel mult o trezire în așteptare: Chrome trimite zeci de evenimente cât se încarcă o pagină. */
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Căutarea → când era ultima dată pe ecran. Doar în memorie, atinsă doar de bucla din [onServiceConnected]. */
    private val seenAt = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > REMEMBERED
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        stopReading()
        val app = applicationContext
        val reading = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val reports = SearchReports(app, reading)
        reading.launch {
            while (true) {
                wake.receive()
                delay(SETTLE_MS)
                look(app, reports)
            }
        }
        scope = reading
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() == CHROME) wake.trySend(Unit)
    }

    override fun onInterrupt() {
        // Nimic de întrerupt: serviciul nu oferă feedback vocal.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopReading()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopReading()
        super.onDestroy()
    }

    private fun stopReading() {
        scope?.cancel()
        scope = null
    }

    private suspend fun look(app: Context, reports: SearchReports) {
        try {
            // Înainte de a citi ceva: copil, informare citită, pornit pe server.
            if (!ChromeSearch.mayRead(app)) return
            val query = currentSearch() ?: return
            if (isNew(query)) reports.add(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Fereastra aparține altei aplicații și se poate închide chiar cât o citim. Mesajul erorii poate conține text.
            Log.e(TAG, "Citirea din Chrome nu a reușit (${e.javaClass.simpleName})")
        }
    }

    private fun currentSearch(): String? {
        val window = rootInActiveWindow ?: return null
        // `packageNames` filtrează doar evenimentele: între timp în față poate fi altă aplicație.
        if (window.packageName?.toString() != CHROME) return null
        val bar = window.findAccessibilityNodeInfosByViewId(URL_BAR).firstOrNull() ?: return null
        if (bar.isFocused) return null
        val address = bar.text?.toString() ?: return null
        return SearchPages.queryOf(address) { pageTitle(window) }
    }

    /** Titlul e textul paginii întregi (WebView). Căutarea se oprește la ea: ce e înăuntru nu se parcurge. */
    private fun pageTitle(window: AccessibilityNodeInfo): String? {
        val waiting = ArrayDeque(listOf(window))
        repeat(MAX_NODES) {
            val node = waiting.removeFirstOrNull() ?: return null
            if (node.className?.toString() == WEB_VIEW) return (node.text ?: node.contentDescription)?.toString()
            for (i in 0 until node.childCount) node.getChild(i)?.let(waiting::addLast)
        }
        return null
    }

    /** Aceeași pagină derulată, reîncărcată sau redeschisă curând e tot o singură căutare. */
    private fun isNew(query: String): Boolean {
        val key = query.lowercase()
        val now = SystemClock.elapsedRealtime()
        val last = seenAt.remove(key) // la coadă, ca ultimele căutări să fie uitate ultimele
        seenAt[key] = now
        return last == null || now - last > SAME_SEARCH_MS
    }

    private companion object {
        const val TAG = "VatraSearch"
        const val CHROME = "com.android.chrome"
        const val URL_BAR = "com.android.chrome:id/url_bar"
        const val WEB_VIEW = "android.webkit.WebView"
        const val SETTLE_MS = 1_000L
        const val SAME_SEARCH_MS = 10 * 60 * 1000L
        const val REMEMBERED = 50
        const val MAX_NODES = 200
    }
}
