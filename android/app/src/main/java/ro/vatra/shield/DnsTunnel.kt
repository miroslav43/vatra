package ro.vatra.shield

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.model.Category
import ro.vatra.core.model.ShieldAction
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Bucla tunelului: citește pachetele din interfața VPN pe un fir dedicat și răspunde la fiecare
 * interogare DNS.
 *
 *  - BLOCK → NXDOMAIN scris imediat, pe același fir (fără rețea, mult sub 50 ms);
 *  - ALLOW → interogarea pleacă pe [scope] (IO) la serverul real prin [forwarder]; răspunsul se scrie
 *    înapoi în tunel. Dacă niciun server nu răspunde, aplicația primește SERVFAIL;
 *  - domeniu necunoscut, dar suspect → ALLOW ca mai sus, cu TTL scurt, plus [onSuspicious];
 *  - pagină de căutare Google sau YouTube → adresa ei sigură ([SafeSearch]), scrisă imediat, fără upstream;
 *  - întrebare care nu se citește sau nume care nu e nume de gazdă (și nu e în liste) → NXDOMAIN, fără
 *    upstream: ce nu putem verifica nu trece.
 *
 * Oprirea: [stop] pune un semn, iar bucla (care așteaptă cu `poll` cel mult [POLL_TIMEOUT_MS]) iese și
 * închide ea descriptorul, ca să nu citească niciodată dintr-un descriptor închis de alt fir.
 */
internal class DnsTunnel(
    private val tun: ParcelFileDescriptor,
    private val forwarder: DnsForwarder,
    private val scope: CoroutineScope,
    private val onBlocked: (domain: String, category: Category) -> Unit,
    private val onSuspicious: (domain: String) -> Unit,
    /** „Modul restricționat” strict pe YouTube (treptele 1–2 ale zonei copilului); altfel cel moderat. */
    private val strictYoutube: () -> Boolean = { false },
) {
    @Volatile
    private var active = true
    private val output = FileOutputStream(tun.fileDescriptor)
    private val writeLock = Any()
    private val thread = Thread(::loop, "vatra-shield-dns")

    fun start() {
        thread.start()
    }

    fun stop() {
        active = false
    }

    private fun loop() {
        val input = FileInputStream(tun.fileDescriptor)
        val pollFds = arrayOf(StructPollfd().apply {
            fd = tun.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        })
        val buffer = ByteArray(MAX_PACKET)
        try {
            while (active) {
                if (!waitReadable(pollFds)) continue
                val length = input.read(buffer)
                if (length < 0) break
                if (length > 0) handle(buffer, length)
            }
        } catch (e: IOException) {
            if (active) Log.w(TAG, "Tunelul s-a închis: ${e.javaClass.simpleName}")
        } catch (e: ErrnoException) {
            if (active) Log.w(TAG, "Tunelul a dat eroare la poll: ${e.errno}")
        } finally {
            active = false
            closeQuietly()
            Log.i(TAG, "Bucla tunelului s-a oprit")
        }
    }

    /** true dacă tunelul are un pachet de citit; false la expirare sau întrerupere. Aruncă dacă s-a închis. */
    private fun waitReadable(pollFds: Array<StructPollfd>): Boolean {
        val ready = try {
            Os.poll(pollFds, POLL_TIMEOUT_MS)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EINTR) return false
            throw e
        }
        if (ready <= 0) return false
        val revents = pollFds[0].revents.toInt()
        if (revents and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) {
            throw IOException("Interfața VPN nu mai este disponibilă")
        }
        return revents and OsConstants.POLLIN != 0
    }

    private fun handle(buffer: ByteArray, length: Int) {
        val query = DnsPacket.parse(buffer, length) ?: return     // nu e DNS pe UDP/IPv4: se aruncă
        if (!query.questionReadable) {
            // Întrebare trunchiată sau cu compresie: nu se poate verifica, deci nu pleacă la upstream.
            write(DnsPacket.nxdomain(query))
            return
        }
        if (query.labels.isEmpty()) {
            // Rădăcina („.”): nu e un domeniu de blocat.
            scope.launch { forward(query, pending = false) }
            return
        }
        val decision = ShieldRules.decide(query.labels)
        if (decision.action == ShieldAction.BLOCK) {
            write(DnsPacket.nxdomain(query))
            val reported = query.name?.let(ShieldRules::normalize) ?: decision.matched
            if (reported != null) onBlocked(reported, decision.category)
            return
        }
        val name = query.name
        if (name == null) {
            // Nume care nu e nume de gazdă (octeți ciudați, „.” într-o etichetă, prea lung) și nu e în liste:
            // NXDOMAIN, fără upstream, ca un wildcard de sub un domeniu blocat să nu treacă neverificat.
            write(DnsPacket.nxdomain(query))
            return
        }
        val safe = if (ShieldRules.pausedNow()) null else SafeSearch.addressesFor(name, strictYoutube())
        if (safe != null) {
            write(DnsPacket.safeAnswer(query, safe, SAFE_TTL_SECONDS))
            return
        }
        if (decision.shouldClassify) onSuspicious(ShieldRules.normalize(name))
        scope.launch { forward(query, pending = decision.shouldClassify) }
    }

    private fun forward(query: DnsQuery, pending: Boolean) {
        val response = forwarder.resolve(query)
        if (response == null) {
            write(DnsPacket.servfail(query))
            return
        }
        val payload = if (pending) DnsPacket.clampTtl(response, PENDING_TTL_SECONDS) else response
        try {
            write(DnsPacket.wrapResponse(query, payload))
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Răspunsul DNS nu încape într-un pachet IPv4")
            write(DnsPacket.servfail(query))
        }
    }

    private fun write(packet: ByteArray) {
        if (!active) return
        synchronized(writeLock) {
            try {
                output.write(packet)
            } catch (e: IOException) {
                if (active) Log.w(TAG, "Nu pot scrie în tunel: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun closeQuietly() {
        synchronized(writeLock) {
            try {
                tun.close()
            } catch (e: IOException) {
                Log.w(TAG, "Descriptorul tunelului nu s-a închis curat", e)
            }
        }
    }

    companion object {
        private const val TAG = "VatraShield"
        private const val MAX_PACKET = 32_767
        private const val POLL_TIMEOUT_MS = 500
        /** TTL-ul maxim pentru un domeniu aflat la clasificare: după verdict, telefonul întreabă iar repede. */
        private const val PENDING_TTL_SECONDS = 5L
        /** Scurt, ca la sfârșitul unei pauze pe televizor aplicațiile să întrebe iar repede. */
        private const val SAFE_TTL_SECONDS = 60L
    }
}
