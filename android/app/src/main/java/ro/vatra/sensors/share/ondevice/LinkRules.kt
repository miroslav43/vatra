package ro.vatra.sensors.share.ondevice

import java.text.Normalizer
import java.util.regex.Pattern as JPattern

/** Riscul unui link, ca `LinkAssessment.risk` de pe server. */
internal enum class LinkRisk(val wire: String) { NONE("none"), LOW("low"), MEDIUM("medium"), HIGH("high") }

/**
 * Analiza locală a linkurilor, fără rețea: aceeași logică cu `rules.extract_links`, `rules._split`
 * (adică `urllib.parse.urlsplit` din Python 3.12, cu verificările lui) și `rules.assess_link`.
 * Contează doar nivelul de risc; motivele nu ajung pe ecran.
 */
internal class LinkRules(
    private val linkRegex: JPattern,
    private val stripTrailing: Set<Char>,
    private val callToAction: JPattern,
    private val confidence: Map<LinkRisk, Double>,
    private val ctaConfidence: Double,
    private val lists: LinkLists,
    private val webScheme: JPattern,
) {

    /** Listele și punctajul din `rules.py`. */
    class LinkLists(
        val shorteners: Set<String>,
        val riskyTlds: Set<String>,
        val brandTokens: Set<String>,
        val brandParts: List<String>,
        val official: Set<String>,
        val secondLevel: Set<String>,
        val points: Map<String, Int>,
        val highScore: Int,
        val mediumScore: Int,
        val minHyphens: Int,
    )

    /** Linkurile exact cum apar în text, fără punctuația de la final, fără repetări. */
    fun extract(text: String): List<String> {
        val found = LinkedHashSet<String>()
        val matcher = linkRegex.matcher(text)
        while (matcher.find()) {
            val link = matcher.group().trimEnd { it in stripTrailing }
            if (link.isNotEmpty()) found += link
        }
        return found.toList()
    }

    /** Încrederea pentru tiparul „link suspect” (`rules._link_confidence`); [folded] = textul normalizat. */
    fun confidence(link: String, folded: String): Double {
        val risk = assess(link)
        if (risk == LinkRisk.LOW && callToAction.matcher(folded).find()) return ctaConfidence
        return confidence[risk] ?: 0.0
    }

    fun assess(url: String): LinkRisk {
        val parsed = UrlSplit.split(url, webScheme) ?: return LinkRisk.HIGH
        val host = parsed.hostname.lowercase().removePrefix("www.")
        if (host.isEmpty()) return LinkRisk.MEDIUM
        if ('@' in parsed.netloc || '\\' in url || parsed.netloc.endsWith(':')) return LinkRisk.HIGH
        val registered = registered(host)
        if (registered in lists.official || host in lists.official) return LinkRisk.NONE
        if (parsed.ipLiteral || isIpv4(host)) return LinkRisk.HIGH
        if ("xn--" in host) return LinkRisk.HIGH
        return scored(host, registered)
    }

    private fun scored(host: String, registered: String): LinkRisk {
        val checks = listOf(
            "shortener" to (registered in lists.shorteners),
            "risky_tld" to (host.substringAfterLast('.') in lists.riskyTlds),
            "brand" to looksLikeBrand(host),
            "hyphens" to (host.count { it == '-' } >= lists.minHyphens),
        )
        val score = checks.filter { it.second }.sumOf { lists.points.getValue(it.first) }
        return when {
            score >= lists.highScore -> LinkRisk.HIGH
            score >= lists.mediumScore -> LinkRisk.MEDIUM
            else -> LinkRisk.LOW
        }
    }

    private fun registered(host: String): String {
        val labels = host.split(".")
        val parts = if (labels.size >= 3 && labels[labels.size - 2] in lists.secondLevel) 3 else 2
        return labels.takeLast(parts).joinToString(".")
    }

    private fun looksLikeBrand(host: String): Boolean =
        host.split('.', '-').any { it in lists.brandTokens } || lists.brandParts.any { it in host }

    /** `ipaddress.IPv4Address`: patru octeți zecimali, fără zerouri la început, cel mult 255. */
    private fun isIpv4(host: String): Boolean {
        val octets = host.split(".")
        return octets.size == IPV4_OCTETS && octets.all(::isOctet)
    }

    private fun isOctet(octet: String): Boolean {
        if (octet.isEmpty() || octet.length > MAX_OCTET_DIGITS || !octet.all { it in '0'..'9' }) return false
        if (octet != "0" && octet[0] == '0') return false
        return octet.toInt() <= MAX_OCTET
    }

    private companion object {
        const val IPV4_OCTETS = 4
        const val MAX_OCTET_DIGITS = 3
        const val MAX_OCTET = 255
    }
}

/**
 * `urllib.parse.urlsplit` din Python 3.12 (cu `.port` și `.hostname`), redus la ce folosește
 * `rules._split`: întoarce null exact când Python aruncă ValueError.
 */
internal object UrlSplit {

    class Parsed(val netloc: String, val hostname: String, val ipLiteral: Boolean)

    private const val SCHEME_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+-."
    private const val MAX_PORT = 65535
    private const val CONTROL_MAX = 0x20
    private const val DELETE = 0x7f
    private const val ASCII_LIMIT = 0x80
    private val NETLOC_END = charArrayOf('/', '?', '#')
    private val IPV_FUTURE = JPattern.compile("v[a-fA-F0-9]+\\.[^\\n]+")

    fun split(url: String, webScheme: JPattern): Parsed? {
        // ca un browser: „\” devine „/”, iar caracterele de control și spațiile dispar
        val cleaned = url.replace('\\', '/').filterNot { it.code <= CONTROL_MAX || it.code == DELETE }
        val candidate = if (webScheme.matcher(cleaned).lookingAt()) cleaned else "http://$cleaned"
        val netloc = netlocOf(candidate)
        if (!bracketsValid(netloc) || !nfkcValid(netloc)) return null
        val hostinfo = netloc.substringAfterLast('@')
        val bracketed = hostinfo.contains('[')
        val hostname: String
        val port: String
        if (bracketed) {
            val inside = hostinfo.substringAfter('[')
            hostname = inside.substringBefore(']')
            port = if (']' in inside) inside.substringAfter(']').substringAfter(':', "") else ""
        } else {
            hostname = hostinfo.substringBefore(':')
            port = hostinfo.substringAfter(':', "")
        }
        if (port.isNotEmpty() && !validPort(port)) return null
        // cu paranteze, doar o adresă IPv6 validă ajunge aici (sau forma „v1.x”, care nu e IP)
        return Parsed(netloc, hostname, ipLiteral = bracketed && !hostname.startsWith('v'))
    }

    private fun netlocOf(candidate: String): String {
        val colon = candidate.indexOf(':')
        var rest = candidate
        val first = candidate.firstOrNull()
        if (colon > 0 && first != null && first.code < ASCII_LIMIT && first.isLetter() &&
            candidate.substring(0, colon).all { it in SCHEME_CHARS }
        ) {
            rest = candidate.substring(colon + 1)
        }
        if (!rest.startsWith("//")) return ""
        val end = rest.indexOfAny(NETLOC_END, startIndex = 2).let { if (it < 0) rest.length else it }
        return rest.substring(2, end)
    }

    /** `urlsplit` + `_check_bracketed_netloc`: parantezele drepte doar în jurul unui IPv6 valid. */
    private fun bracketsValid(netloc: String): Boolean {
        val open = '[' in netloc
        val close = ']' in netloc
        if (open != close) return false
        if (!open) return true
        val hostAndPort = netloc.substringAfterLast('@')
        val hostname: String
        if ('[' in hostAndPort) {
            if (hostAndPort.substringBefore('[').isNotEmpty()) return false
            val inside = hostAndPort.substringAfter('[')
            hostname = inside.substringBefore(']')
            val after = if (']' in inside) inside.substringAfter(']') else ""
            if (after.isNotEmpty() && !after.startsWith(':')) return false
        } else {
            hostname = hostAndPort.substringBefore(':')
        }
        return bracketedHostValid(hostname)
    }

    /**
     * `_check_bracketed_host`: „v…” trebuie să fie de forma IPvFuture; altfel Python cere un IPv6 valid.
     * Un IPv6 valid duce oricum la risc mare (adresă IP), iar unul invalid tot la risc mare (adresă
     * stricată), deci IPv6-ul nu se validează complet: ce are „:” trece și [Parsed.ipLiteral] îl
     * tratează ca IP; restul (gol, IPv4, un nume) e respins, ca în Python.
     */
    private fun bracketedHostValid(hostname: String): Boolean =
        if (hostname.startsWith('v')) IPV_FUTURE.matcher(hostname).matches() else ':' in hostname

    /** `_checknetloc`: caractere care, după NFKC, ar schimba unde duce adresa. */
    private fun nfkcValid(netloc: String): Boolean {
        if (netloc.isEmpty() || netloc.all { it.code < ASCII_LIMIT }) return true
        val stripped = netloc.filterNot { it in "@:#?" }
        val normalized = Normalizer.normalize(stripped, Normalizer.Form.NFKC)
        if (stripped == normalized) return true
        return normalized.none { it in "/?#@:" }
    }

    private fun validPort(port: String): Boolean {
        if (!port.all { it in '0'..'9' }) return false
        val significant = port.trimStart('0')
        return significant.length <= MAX_PORT.toString().length && (significant.toIntOrNull() ?: 0) <= MAX_PORT
    }
}
