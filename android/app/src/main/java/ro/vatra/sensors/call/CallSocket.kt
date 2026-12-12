package ro.vatra.sensors.call

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import retrofit2.HttpException
import ro.vatra.core.model.WsClientMessage
import ro.vatra.core.model.WsServerMessage
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.core.net.WsCodec
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * WebSocket-ul /v1/companion/call (00-MASTER §3): cadre binare PCM s16le 16 kHz mono și mesaje text JSON.
 *
 * - la fiecare deschidere (și după o reconectare) trimite [hello]: `call_started` sau `listen`;
 * - mesajele de la server trec prin WsCodec.decodeServer; un tip necunoscut se ignoră, textul nu se loghează;
 * - la cădere se reconectează de câteva ori, cu pauze tot mai mari; apoi cheamă [Listener.onGaveUp];
 * - cadrele audio se trimit doar cât conexiunea e deschisă; între timp se aruncă (nu se păstrează nimic).
 *
 * Callback-urile către [Listener] vin pe firul principal.
 */
internal class CallSocket(
    private val hello: () -> WsClientMessage,
    private val listener: Listener,
) {
    interface Listener {
        fun onServerMessage(message: WsServerMessage)

        /** [userMessage] este null când serverul a încheiat normal sesiunea. */
        fun onGaveUp(userMessage: String?)
    }

    private val client: OkHttpClient = Net.okHttp().newBuilder()
        .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var open = false

    @Volatile
    private var closing = false

    private var generation = 0
    private var attempts = 0
    private var openedAt: Long? = null

    /** Firul principal. */
    fun connect() {
        if (closing) return
        generation++
        open = false
        socket = client.newWebSocket(Net.wsRequest(PATH), ConnectionListener(generation))
    }

    /** Orice fir. Întoarce false dacă mesajul nu a putut pleca (conexiune închisă sau în reconectare). */
    fun send(message: WsClientMessage): Boolean {
        val ws = socket ?: return false
        return open && ws.send(WsCodec.encode(message))
    }

    /** Orice fir (firul audio). Copiază cadrul; tamponul poate fi refolosit imediat. */
    fun sendAudio(buffer: ByteArray, length: Int): Boolean {
        val ws = socket ?: return false
        return open && ws.send(buffer.toByteString(0, length))
    }

    /** Închidere curată: mesajele deja trimise (de ex. call_ended) pleacă înaintea cadrului de închidere. */
    fun close() {
        closing = true
        main.removeCallbacksAndMessages(null)
        open = false
        socket?.close(NORMAL_CLOSURE, null)
        socket = null
    }

    private fun onOpened(gen: Int, ws: WebSocket) {
        if (gen != generation || closing) return
        open = true
        // attempts NU se resetează aici: serverul acceptă întâi și închide abia apoi (4401, 4503),
        // deci un handshake reușit nu înseamnă o conexiune bună. Se resetează în onDropped,
        // doar dacă conexiunea a ținut cel puțin STABLE_MS.
        openedAt = SystemClock.elapsedRealtime()
        ws.send(WsCodec.encode(hello()))
        Log.i(TAG, "Conectat la server")
    }

    private fun onDropped(gen: Int, error: Throwable?, httpCode: Int?, closeCode: Int?) {
        if (gen != generation || closing) return
        val lasted = openedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0L
        openedAt = null
        if (lasted >= STABLE_MS) attempts = 0
        open = false
        socket = null
        when {
            closeCode == NORMAL_CLOSURE -> {
                Log.i(TAG, "Serverul a încheiat sesiunea")
                listener.onGaveUp(null)
            }
            httpCode == HTTP_UNAUTHORIZED || httpCode == HTTP_FORBIDDEN ||
                closeCode == POLICY_VIOLATION || closeCode == CLOSE_UNAUTHORIZED -> {
                Log.w(TAG, "Serverul a refuzat conexiunea (http=$httpCode, close=$closeCode)")
                listener.onGaveUp(userMessage(error, httpCode ?: HTTP_UNAUTHORIZED))
            }
            closeCode == CLOSE_STT_UNAVAILABLE -> {
                Log.w(TAG, "Transcrierea nu e disponibilă pe server (close=$closeCode)")
                listener.onGaveUp(STT_UNAVAILABLE_MESSAGE)
            }
            closeCode == CLOSE_SERVER_ERROR -> {
                Log.w(TAG, "Eroare pe server (close=$closeCode)")
                listener.onGaveUp(SERVER_ERROR_MESSAGE)
            }
            attempts < MAX_RECONNECTS -> {
                val delayMs = BASE_DELAY_MS shl attempts
                attempts++
                Log.w(TAG, "Conexiune pierdută (http=$httpCode, close=$closeCode); reîncerc în $delayMs ms")
                main.postDelayed({ connect() }, delayMs)
            }
            else -> {
                Log.w(TAG, "Renunț după $MAX_RECONNECTS reconectări")
                listener.onGaveUp(userMessage(error, httpCode))
            }
        }
    }

    private fun userMessage(error: Throwable?, httpCode: Int?): String {
        if (httpCode != null && httpCode >= HTTP_BAD_REQUEST) {
            val response = retrofit2.Response.error<Unit>(httpCode, "".toResponseBody(null))
            return NetErrors.userMessage(HttpException(response))
        }
        return NetErrors.userMessage(error ?: IOException("conexiune închisă"))
    }

    private inner class ConnectionListener(private val gen: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            main.post { onOpened(gen, webSocket) }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = WsCodec.decodeServer(text) ?: return
            main.post { if (gen == generation && !closing) listener.onServerMessage(message) }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            // Serverul nu trimite cadre binare; le ignorăm.
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            main.post { onDropped(gen, error = null, httpCode = null, closeCode = code) }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val code = response?.code
            response?.close()
            main.post { onDropped(gen, error = t, httpCode = code, closeCode = null) }
        }
    }

    companion object {
        private const val TAG = "VatraCallSocket"
        private const val PATH = "companion/call"
        private const val PING_SECONDS = 15L
        private const val MAX_RECONNECTS = 4
        private const val BASE_DELAY_MS = 1_000L
        private const val NORMAL_CLOSURE = 1000
        private const val POLICY_VIOLATION = 1008
        // codurile serverului (backend/app/api/routes_companion.py)
        private const val CLOSE_SERVER_ERROR = 1011
        private const val CLOSE_UNAUTHORIZED = 4401
        private const val CLOSE_STT_UNAVAILABLE = 4503
        private const val STABLE_MS = 10_000L
        private const val STT_UNAVAILABLE_MESSAGE =
            "Nu pot asculta apelul acum: transcrierea nu merge pe server. Dacă ceva pare ciudat, închide și sună pe cineva cunoscut."
        private const val SERVER_ERROR_MESSAGE =
            "Serverul Vatra nu răspunde acum. Dacă ceva pare ciudat, închide și sună pe cineva cunoscut."
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
    }
}
