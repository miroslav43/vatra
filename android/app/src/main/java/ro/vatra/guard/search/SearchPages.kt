package ro.vatra.guard.search

import java.net.URLDecoder

/**
 * Ce s-a căutat, din adresa unei pagini de rezultate (Kotlin pur). Aceleași motoare ca în
 * `extension/background/sites.js`, plus YouTube, care în extensie are pagina lui.
 */
internal object SearchPages {

    private class Engine(val host: Regex, val path: Regex, val param: String, val google: Boolean = false)

    private val ENGINES = listOf(
        Engine(Regex("^google\\.[a-z]{2,3}(\\.[a-z]{2})?$"), Regex("^/search$"), "q", google = true),
        Engine(Regex("^(m\\.)?youtube\\.com$"), Regex("^/results$"), "search_query"),
        Engine(Regex("^(.+\\.)?bing\\.com$"), Regex("^/(images/|videos/|news/)?search$"), "q"),
        Engine(Regex("^(html\\.)?duckduckgo\\.com$"), Regex("^/(html/?)?$"), "q"),
        Engine(Regex("^(.+\\.)?search\\.yahoo\\.com$"), Regex("^/(mobile/s|search.*)$"), "p"),
        Engine(Regex("^(.+\\.)?ecosia\\.org$"), Regex("^/(search|images|videos|news)$"), "q"),
        Engine(Regex("^search\\.brave\\.com$"), Regex("^/(search|images|videos|news)$"), "q"),
        Engine(Regex("^(.+\\.)?yandex\\.[a-z]{2,3}$"), Regex("^/(search|images/search)(/touch)?/?$"), "text"),
        Engine(Regex("^(.+\\.)?startpage\\.com$"), Regex("^/((do/)?search|sp/search)$"), "query"),
    )

    /** „cum se face un zmeu - Căutare Google” */
    private val GOOGLE_TITLE = Regex("^(.+) [-–—] (?:Căutare Google|Google Search)$")
    private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val CUT_ESCAPE = Regex("%[0-9A-Fa-f]?$")
    private val SPACES = Regex("\\s+")
    private const val MAX_QUERY = 200

    /**
     * Căutarea din [address], cum o arată bara lui Chrome, deci și fără `https://`; null dacă nu e o pagină de rezultate.
     *
     * [title] se citește doar pe paginile Google: Chrome poate scurta o adresă lungă, iar titlul are căutarea întreagă.
     */
    fun queryOf(address: String, title: () -> String?): String? {
        val url = address.trim().replace(SCHEME, "").substringBefore('#')
        val location = url.substringBefore('?')
        val host = location.substringBefore('/').lowercase().removePrefix("www.")
        val engine = ENGINES.firstOrNull { it.host.matches(host) } ?: return null
        if (!engine.path.matches("/" + location.substringAfter('/', ""))) return null
        val typed = parameter(url.substringAfter('?', ""), engine.param)
        val whole = if (engine.google) title()?.let { GOOGLE_TITLE.find(clean(it))?.groupValues?.get(1) } else null
        // Cât se încarcă o pagină nouă, titlul e încă al celei vechi: contează doar dacă o continuă pe cea din adresă.
        val query = if (whole != null && (typed == null || whole.startsWith(typed, ignoreCase = true))) whole else typed
        return query?.take(MAX_QUERY)?.trim()?.ifEmpty { null }
    }

    private fun parameter(query: String, name: String): String? =
        query.split('&').firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')?.let { clean(decode(it)) }?.ifEmpty { null }

    /** Adresa poate fi tăiată chiar în mijlocul unui „%C4%83”. */
    private fun decode(raw: String): String = try {
        URLDecoder.decode(raw.trimEnd('…').replace(CUT_ESCAPE, ""), "UTF-8").trimEnd('�')
    } catch (_: IllegalArgumentException) {
        raw.replace('+', ' ') // un „%” scris ca atare: adresa e deja pe înțelesul omului
    }

    private fun clean(text: String): String = text.replace(SPACES, " ").trim()
}
