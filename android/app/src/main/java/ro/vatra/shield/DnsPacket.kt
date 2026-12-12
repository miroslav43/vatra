package ro.vatra.shield

import java.util.concurrent.atomic.AtomicInteger

/*
 * Pachetele din tunelul scutului: IPv4 → UDP → DNS. Kotlin pur, fără API-uri Android, ca să se poată
 * verifica pe JVM-ul de pe laptop.
 *
 * Tunelul primește doar ce merge spre serverul DNS virtual (ruta /32), deci practic doar interogări DNS
 * pe UDP. Restul (TCP spre portul 53 sau 853, fragmente IP) se aruncă: rezolvatorul Android revine singur
 * la UDP. Răspunsurile le construim noi: NXDOMAIN la blocare, SERVFAIL când serverul real nu răspunde,
 * iar răspunsul real se reîmpachetează cu antetele IP/UDP inversate și sumele de control recalculate.
 */

/**
 * O interogare DNS citită din tunel. Tablourile se copiază la citire și nu se mai modifică.
 *
 * @property labels etichetele întrebării, cu litere mici, exact cum au venit: o etichetă poate conține orice
 *   octet, inclusiv „.”, care NU devine separator. Goală pentru rădăcină sau dacă întrebarea nu se citește.
 * @property questionReadable prima întrebare s-a putut citi (netrunchiată, fără pointer de compresie).
 * @property name numele întrebat, fără punct final, doar dacă e un nume de gazdă valid (toate etichetele
 *   din [a-z0-9-_], cel mult 253 de caractere); altfel null, iar tunelul nu îl trimite la upstream.
 * @property type tipul întrebat (1 = A, 28 = AAAA, 65 = HTTPS…); 0 dacă întrebarea nu se poate citi.
 */
class DnsQuery internal constructor(
    internal val sourceAddress: ByteArray,
    internal val destinationAddress: ByteArray,
    val sourcePort: Int,
    val destinationPort: Int,
    val id: Int,
    internal val flags: Int,
    val labels: List<String>,
    val questionReadable: Boolean,
    val name: String?,
    val type: Int,
    internal val message: ByteArray,
    /** Sfârșitul primei întrebări în mesaj (după QTYPE și QCLASS); 0 dacă întrebarea nu se poate citi. */
    internal val questionEnd: Int,
) {
    /** O copie a mesajului DNS, exact cum l-a trimis aplicația. */
    fun messageCopy(): ByteArray = message.copyOf()
}

object DnsPacket {
    const val DNS_PORT = 53
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3

    private const val IPV4_HEADER = 20
    private const val UDP_HEADER = 8
    private const val DNS_HEADER = 12
    private const val PROTOCOL_UDP = 17
    private const val IP_VERSION_4 = 4
    private const val IP_TTL = 64
    private const val IP_FLAG_DONT_FRAGMENT = 0x4000
    private const val IP_FRAGMENT_MASK = 0x3FFF   // MF + offset
    private const val MAX_IP_PACKET = 0xFFFF
    private const val MAX_LABEL = 63
    private const val MAX_NAME = 253
    private const val TYPE_OPT = 41
    private const val CLASS_IN = 1
    private const val NAME_POINTER = 0xC00C      // numele din întrebare, de la poziția 12

    private const val FLAG_QR = 0x8000
    private const val FLAG_OPCODE = 0x7800
    private const val FLAG_RD_CD = 0x0110        // copiate din cerere
    private const val FLAG_RA = 0x0080

    private val identification = AtomicInteger(0)

    /**
     * Citește un pachet din tunel. Întoarce null dacă nu e o interogare DNS standard (IPv4, UDP spre
     * portul 53, QR=0, opcode QUERY, cel puțin o întrebare) sau dacă pachetul e stricat ori fragmentat.
     */
    fun parse(packet: ByteArray, length: Int): DnsQuery? {
        if (length < IPV4_HEADER || length > packet.size) return null
        if (u8(packet, 0) ushr 4 != IP_VERSION_4) return null
        val ihl = (u8(packet, 0) and 0x0F) * 4
        val total = u16(packet, 2)
        if (ihl < IPV4_HEADER || total > length || total < ihl + UDP_HEADER) return null
        if (u16(packet, 6) and IP_FRAGMENT_MASK != 0) return null
        if (u8(packet, 9) != PROTOCOL_UDP) return null

        val destinationPort = u16(packet, ihl + 2)
        val udpLength = u16(packet, ihl + 4)
        if (destinationPort != DNS_PORT) return null
        if (udpLength < UDP_HEADER + DNS_HEADER || ihl + udpLength > total) return null

        val message = packet.copyOfRange(ihl + UDP_HEADER, ihl + udpLength)
        val flags = u16(message, 2)
        if (flags and FLAG_QR != 0 || flags and FLAG_OPCODE != 0) return null
        if (u16(message, 4) < 1) return null

        val question = readQuestion(message)
        return DnsQuery(
            sourceAddress = packet.copyOfRange(12, 16),
            destinationAddress = packet.copyOfRange(16, 20),
            sourcePort = u16(packet, ihl),
            destinationPort = destinationPort,
            id = u16(message, 0),
            flags = flags,
            labels = question?.labels.orEmpty(),
            questionReadable = question != null,
            name = question?.name,
            type = question?.type ?: 0,
            message = message,
            questionEnd = question?.end ?: 0,
        )
    }

    /** Răspunsul de blocare: „domeniul nu există”, cu întrebarea copiată. */
    fun nxdomain(query: DnsQuery): ByteArray = wrapResponse(query, errorMessage(query, RCODE_NXDOMAIN))

    /** Răspunsul când serverul DNS real nu a răspuns: aplicația află imediat, nu după 5 secunde. */
    fun servfail(query: DnsQuery): ByteArray = wrapResponse(query, errorMessage(query, RCODE_SERVFAIL))

    /**
     * Răspunsul cu adresa căutării sigure ([SafeSearch]): A sau AAAA după întrebare, cu TTL [ttlSeconds]; la alt tip
     * (HTTPS, MX…) răspunsul e gol, fără eroare, ca aplicația să rămână la adresele A/AAAA.
     */
    fun safeAnswer(query: DnsQuery, addresses: SafeSearch.Addresses, ttlSeconds: Long): ByteArray {
        val questionBytes = query.questionEnd - DNS_HEADER
        val rdata = when (query.type) {
            TYPE_A -> addresses.ipv4
            TYPE_AAAA -> addresses.ipv6
            else -> null
        }
        val answerBytes = if (rdata != null) 12 + rdata.size else 0
        val out = ByteArray(DNS_HEADER + questionBytes + answerBytes)
        putU16(out, 0, query.id)
        putU16(out, 2, FLAG_QR or (query.flags and FLAG_RD_CD) or FLAG_RA)
        putU16(out, 4, 1)
        putU16(out, 6, if (rdata != null) 1 else 0)
        query.message.copyInto(out, DNS_HEADER, DNS_HEADER, query.questionEnd)
        if (rdata != null) {
            var pos = DNS_HEADER + questionBytes
            putU16(out, pos, NAME_POINTER)
            putU16(out, pos + 2, query.type)
            putU16(out, pos + 4, CLASS_IN)
            putU32(out, pos + 6, ttlSeconds)
            putU16(out, pos + 10, rdata.size)
            pos += 12
            rdata.copyInto(out, pos)
        }
        return wrapResponse(query, out)
    }

    /** true dacă [response] (primii [length] octeți) este răspunsul la [query]: același id și QR=1. */
    fun isResponseTo(query: DnsQuery, response: ByteArray, length: Int): Boolean =
        length >= DNS_HEADER && length <= response.size &&
            u16(response, 0) == query.id && u16(response, 2) and FLAG_QR != 0

    /**
     * Împachetează un mesaj DNS de răspuns într-un pachet IPv4/UDP de la serverul virtual către aplicația
     * care a întrebat (adresele și porturile cererii, inversate), cu ambele sume de control calculate.
     */
    fun wrapResponse(query: DnsQuery, dnsMessage: ByteArray): ByteArray {
        val udpLength = UDP_HEADER + dnsMessage.size
        val total = IPV4_HEADER + udpLength
        require(total <= MAX_IP_PACKET) { "Răspunsul DNS este prea mare pentru un pachet IPv4" }
        val out = ByteArray(total)

        out[0] = 0x45.toByte()                         // IPv4, antet de 20 de octeți
        putU16(out, 2, total)
        putU16(out, 4, identification.incrementAndGet() and 0xFFFF)
        putU16(out, 6, IP_FLAG_DONT_FRAGMENT)
        out[8] = IP_TTL.toByte()
        out[9] = PROTOCOL_UDP.toByte()
        query.destinationAddress.copyInto(out, 12)     // de la serverul virtual
        query.sourceAddress.copyInto(out, 16)          // către aplicație
        putU16(out, 10, finish(sum(out, 0, IPV4_HEADER, 0L)))

        putU16(out, IPV4_HEADER, query.destinationPort)
        putU16(out, IPV4_HEADER + 2, query.sourcePort)
        putU16(out, IPV4_HEADER + 4, udpLength)
        dnsMessage.copyInto(out, IPV4_HEADER + UDP_HEADER)
        putU16(out, IPV4_HEADER + 6, udpChecksum(out, udpLength))
        return out
    }

    /**
     * O copie a mesajului în care niciun TTL nu depășește [maxTtlSeconds] (înregistrarea OPT nu se
     * atinge: acolo câmpul înseamnă altceva). Folosită pentru domeniile suspecte aflate la clasificare,
     * ca telefonul să nu țină adresa în cache: după un verdict BLOCK, cererea următoare ajunge iar la noi.
     * Dacă mesajul nu se poate citi, îl întoarce neschimbat.
     */
    fun clampTtl(message: ByteArray, maxTtlSeconds: Long): ByteArray {
        if (message.size < DNS_HEADER) return message
        val out = message.copyOf()
        var pos = DNS_HEADER
        repeat(u16(out, 4)) {
            pos = skipName(out, pos) ?: return message
            pos += 4
            if (pos > out.size) return message
        }
        val records = u16(out, 6) + u16(out, 8) + u16(out, 10)
        repeat(records) {
            pos = skipName(out, pos) ?: return message
            if (pos + 10 > out.size) return message
            if (u16(out, pos) != TYPE_OPT && u32(out, pos + 4) > maxTtlSeconds) {
                putU32(out, pos + 4, maxTtlSeconds)
            }
            pos += 10 + u16(out, pos + 8)
            if (pos > out.size) return message
        }
        return out
    }

    /** O etichetă de nume de gazdă: 1–63 de caractere din [a-z0-9-_] (fără „.”, spații sau alți octeți). */
    fun isHostLabel(label: String): Boolean =
        label.isNotEmpty() && label.length <= MAX_LABEL && label.all { isHostChar(it) }

    // ------------------------------------------------------------------ interne

    private class Question(val labels: List<String>, val name: String?, val type: Int, val end: Int)

    /** Prima întrebare. null dacă e trunchiată sau folosește compresie (o întrebare nu o folosește). */
    private fun readQuestion(message: ByteArray): Question? {
        var pos = DNS_HEADER
        val labels = ArrayList<String>()
        while (true) {
            if (pos >= message.size) return null
            val len = u8(message, pos++)
            if (len == 0) break
            if (len > MAX_LABEL || pos + len > message.size) return null
            val label = StringBuilder(len)
            for (i in pos until pos + len) label.append(Char(u8(message, i)).lowercaseChar())
            labels.add(label.toString())
            pos += len
        }
        if (pos + 4 > message.size) return null
        val joined = labels.joinToString(".")
        val valid = labels.isNotEmpty() && labels.all { isHostLabel(it) } && joined.length <= MAX_NAME
        return Question(labels, if (valid) joined else null, u16(message, pos), pos + 4)
    }

    private fun isHostChar(c: Char): Boolean = c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_'

    /** Antet + prima întrebare (dacă s-a putut citi), fără înregistrări; EDNS se lasă deoparte. */
    private fun errorMessage(query: DnsQuery, rcode: Int): ByteArray {
        val questionBytes = if (query.questionEnd > DNS_HEADER) query.questionEnd - DNS_HEADER else 0
        val out = ByteArray(DNS_HEADER + questionBytes)
        putU16(out, 0, query.id)
        putU16(out, 2, FLAG_QR or (query.flags and FLAG_RD_CD) or FLAG_RA or rcode)
        putU16(out, 4, if (questionBytes > 0) 1 else 0)
        query.message.copyInto(out, DNS_HEADER, DNS_HEADER, DNS_HEADER + questionBytes)
        return out
    }

    /** Sare peste un nume (etichete sau pointer de compresie); poziția de după el sau null. */
    private fun skipName(message: ByteArray, start: Int): Int? {
        var pos = start
        while (pos < message.size) {
            val len = u8(message, pos)
            when {
                len == 0 -> return pos + 1
                len and 0xC0 == 0xC0 -> return if (pos + 2 <= message.size) pos + 2 else null
                len and 0xC0 != 0 -> return null
                else -> pos += 1 + len
            }
        }
        return null
    }

    /** Suma UDP peste pseudo-antetul IPv4 (sursă, destinație, protocol, lungime) și datagramă. */
    private fun udpChecksum(packet: ByteArray, udpLength: Int): Int {
        var pseudo = sum(packet, 12, 8, 0L)
        pseudo += PROTOCOL_UDP + udpLength
        val result = finish(sum(packet, IPV4_HEADER, udpLength, pseudo))
        return if (result == 0) 0xFFFF else result      // 0 ar însemna „fără sumă”
    }

    private fun sum(data: ByteArray, offset: Int, length: Int, initial: Long): Long {
        var acc = initial
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            acc += (u8(data, i) shl 8) or u8(data, i + 1)
            i += 2
        }
        if (i < end) acc += u8(data, i) shl 8
        return acc
    }

    private fun finish(sum: Long): Int {
        var acc = sum
        while (acc ushr 16 != 0L) acc = (acc and 0xFFFF) + (acc ushr 16)
        return acc.inv().toInt() and 0xFFFF
    }

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun u32(b: ByteArray, i: Int): Long = (u16(b, i).toLong() shl 16) or u16(b, i + 2).toLong()

    private fun putU16(b: ByteArray, i: Int, value: Int) {
        b[i] = (value ushr 8).toByte()
        b[i + 1] = value.toByte()
    }

    private fun putU32(b: ByteArray, i: Int, value: Long) {
        putU16(b, i, (value ushr 16).toInt())
        putU16(b, i + 2, value.toInt())
    }
}
