package ro.vatra.shield

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Trimite o interogare permisă la un server DNS real, printr-un socket protejat cu `protect()` (traficul
 * lui nu intră înapoi în tunel), și întoarce răspunsul. Blochează firul: se cheamă doar de pe IO.
 *
 * Serverele, în ordine: DNS-ul rețelei de dedesubt (Wi-Fi sau date mobile; merge și pe rețelele care
 * blochează DNS-ul public), apoi 1.1.1.1. Câte o încercare de [ATTEMPT_TIMEOUT_MS] pe server, cel mult
 * [MAX_ATTEMPTS], deci în jur de 3 secunde în total.
 */
internal class DnsForwarder(private val vpn: VpnService) {

    private val connectivity: ConnectivityManager? = vpn.getSystemService(ConnectivityManager::class.java)

    /** Un tampon de primire pe fir, refolosit; răspunsul se copiază din el. */
    private val buffers = ThreadLocal.withInitial { ByteArray(MAX_DNS_MESSAGE) }

    /** Răspunsul DNS pentru [query], sau null dacă niciun server nu a răspuns la timp. */
    fun resolve(query: DnsQuery): ByteArray? {
        val message = query.messageCopy()
        for (server in upstreams().take(MAX_ATTEMPTS)) {
            ask(server, message, query)?.let { return it }
        }
        return null
    }

    private fun ask(server: InetAddress, message: ByteArray, query: DnsQuery): ByteArray? = try {
        DatagramSocket().use { socket ->
            if (!vpn.protect(socket)) {
                Log.w(TAG, "protect() a refuzat socketul DNS")
                return null
            }
            socket.soTimeout = ATTEMPT_TIMEOUT_MS
            socket.send(DatagramPacket(message, message.size, server, DnsPacket.DNS_PORT))
            receiveMatching(socket, server, query)
        }
    } catch (e: SocketTimeoutException) {
        null
    } catch (e: IOException) {
        // Fără domeniu în log: doar tipul erorii.
        Log.w(TAG, "Serverul DNS real nu a răspuns: ${e.javaClass.simpleName}")
        null
    }

    /** Primește până vine răspunsul cu același id de la același server; pachetele străine se ignoră. */
    private fun receiveMatching(socket: DatagramSocket, server: InetAddress, query: DnsQuery): ByteArray? {
        val buffer = buffers.get() ?: ByteArray(MAX_DNS_MESSAGE)
        val deadline = System.currentTimeMillis() + ATTEMPT_TIMEOUT_MS
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return null
            socket.soTimeout = remaining.toInt()
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            if (packet.address == server && DnsPacket.isResponseTo(query, buffer, packet.length)) {
                return buffer.copyOf(packet.length)
            }
        }
    }

    /** Primul DNS al rețelei de dedesubt (aplicația e exclusă din VPN, deci o vede direct), apoi rezerva publică. */
    private fun upstreams(): List<InetAddress> {
        val system = try {
            val cm = connectivity
            val network = cm?.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            if (cm == null || network == null || caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                emptyList()
            } else {
                cm.getLinkProperties(network)?.dnsServers.orEmpty()
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Nu pot citi serverele DNS ale rețelei", e)
            emptyList()
        }
        val primary = system.firstOrNull { it.hostAddress != ShieldVpnService.VIRTUAL_DNS }
        return listOfNotNull(primary, FALLBACK).distinct()
    }

    companion object {
        private const val TAG = "VatraShield"
        private const val ATTEMPT_TIMEOUT_MS = 1_500
        private const val MAX_ATTEMPTS = 2
        /** Cel mai mare mesaj DNS pe UDP (64 KiB minus antetele); EDNS poate cere peste 512 octeți. */
        private const val MAX_DNS_MESSAGE = 65_507

        /** 1.1.1.1, dat ca octeți: fără nicio rezolvare de nume. */
        private val FALLBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1))
    }
}
