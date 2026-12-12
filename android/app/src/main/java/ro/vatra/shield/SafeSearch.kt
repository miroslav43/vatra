package ro.vatra.shield

/*
 * Căutarea sigură impusă de scut (Kotlin pur, ca DnsPacket): paginile de căutare Google și YouTube primesc adresele
 * lor „sigure”, publicate de Google pentru școli și familii. Google ascunde atunci imaginile și rezultatele
 * explicite, iar YouTube intră în „Modul restricționat”, în orice browser sau aplicație de pe telefon. Nu e o
 * blocare: totul merge, doar fără ce e explicit. Aceeași regulă pentru Google ca DNS-ul de familie
 * (backend/app/shield/safe_search.py).
 *
 * Bing nu e aici: adresele lui `strict.bing.com` se schimbă, iar una veche ar închide căutarea de tot.
 */
object SafeSearch {

    /** Adresele cu care răspundem: IPv4 (4 octeți) și IPv6 (16 octeți). */
    class Addresses(val ipv4: ByteArray, val ipv6: ByteArray)

    /** forcesafesearch.google.com și restrict.youtube.com (aceeași adresă). */
    private val STRICT = Addresses(
        byteArrayOf(216.toByte(), 239.toByte(), 38, 120),
        ipv6(0x2001, 0x4860, 0x4802, 0x32, 0, 0, 0, 0x78),
    )

    /** restrictmoderate.youtube.com. */
    private val MODERATE = Addresses(
        byteArrayOf(216.toByte(), 239.toByte(), 38, 119),
        ipv6(0x2001, 0x4860, 0x4802, 0x32, 0, 0, 0, 0x77),
    )

    /** Doar paginile de căutare: mail.google.com, docs.google.com și restul rămân neatinse. */
    private val GOOGLE_SEARCH = Regex("^(?:www\\.)?google\\.(?:com?\\.)?[a-z]{2,3}$")
    private val YOUTUBE = setOf(
        "www.youtube.com", "m.youtube.com", "youtubei.googleapis.com", "youtube.googleapis.com", "www.youtube-nocookie.com",
    )

    /**
     * Adresele sigure pentru [name] (nume de gazdă valid, cu litere mici); null dacă numele nu e unul de schimbat.
     * @param strictYoutube „Modul restricționat” strict (treptele 1–2); altfel cel moderat.
     */
    fun addressesFor(name: String, strictYoutube: Boolean): Addresses? = when {
        GOOGLE_SEARCH.matches(name) -> STRICT
        name in YOUTUBE -> if (strictYoutube) STRICT else MODERATE
        else -> null
    }

    private fun ipv6(vararg groups: Int): ByteArray {
        val out = ByteArray(16)
        groups.forEachIndexed { i, group ->
            out[2 * i] = (group ushr 8).toByte()
            out[2 * i + 1] = group.toByte()
        }
        return out
    }
}
