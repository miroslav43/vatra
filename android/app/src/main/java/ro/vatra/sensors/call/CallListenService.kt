package ro.vatra.sensors.call

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.WsAppForeground
import ro.vatra.core.model.WsCallEnded
import ro.vatra.core.model.WsCallStarted
import ro.vatra.core.model.WsClientMessage
import ro.vatra.core.model.WsCorrection
import ro.vatra.core.model.WsListen
import ro.vatra.core.model.WsServerMessage
import java.lang.ref.WeakReference
import java.util.UUID

/**
 * Ascultarea apelului (F1): serviciu în prim-plan de tip microfon, cu notificare vizibilă pe canalul LISTENING.
 *
 * Moduri:
 * - [start]: butonul „Ascultă apelul” (rezerva fără permisiuni speciale); microfonul pornește imediat;
 * - [startForUnknownCall]: din VatraCallScreeningService, înainte să sune; trimite `call_started` cu
 *   `unknown_number=true`, dar deschide microfonul abia când apelul e preluat (modul audio devine IN_CALL);
 * - [startListenOnly]: nu deschide microfonul, trimite `listen` și doar primește avertizările
 *   (al doilea dispozitiv, de ex. laptopul, ascultă apelul).
 *
 * Sunetul pleacă în cadre de ~100 ms pe WebSocket și nu se salvează nicăieri. Când modul audio revine la
 * NORMAL după un apel, serviciul trimite `call_ended` și se oprește. Nu loghează numere, text sau sunet.
 */
class CallListenService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var session: ListenSession? = null

    /** Starea unei ascultări; se creează la pornire și se aruncă la oprire. */
    private inner class ListenSession(val listenOnly: Boolean, var unknownNumber: Boolean) {
        val requestId = "req_" + UUID.randomUUID().toString().replace("-", "")
        val modeWatcher = CallModeWatcher(this@CallListenService) { previous, current -> onAudioMode(previous, current) }
        val socket = CallSocket(hello = ::hello, listener = SocketListener())
        var streamer: AudioStreamer? = null
        var callSeen = false
        var callEndedSent = false
        var bankingReported = false

        fun hello(): WsClientMessage = if (listenOnly) WsListen() else WsCallStarted(unknownNumber = unknownNumber)
    }

    private inner class SocketListener : CallSocket.Listener {
        override fun onServerMessage(message: WsServerMessage) {
            val current = session ?: return
            CallAlerts.onServerMessage(this@CallListenService, message, current.requestId)
        }

        override fun onGaveUp(userMessage: String?) {
            userMessage?.let { CallNotifications.postProblem(this@CallListenService, it) }
            stopListening()
        }
    }

    private val noCallTimeout = Runnable {
        if (session?.callSeen == false) {
            Log.i(TAG, "Niciun apel în ${NO_CALL_TIMEOUT_MS / 1_000} s; opresc ascultarea")
            stopListening()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        active = WeakReference(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListening()
            return START_NOT_STICKY
        }
        val listenOnly = intent?.getBooleanExtra(EXTRA_LISTEN_ONLY, false) ?: false
        val unknownNumber = intent?.getBooleanExtra(EXTRA_UNKNOWN_NUMBER, false) ?: false
        val current = session
        when {
            current == null -> {
                if (!enterForeground(listenOnly)) {
                    intent?.let { CallNotifications.postListenPrompt(this, Intent(it)) }
                    stopListening()
                    return START_NOT_STICKY
                }
                CallNotifications.cancelPrompt(this)
                begin(listenOnly, unknownNumber)
            }
            // Deja în prim-plan (sistemul acceptă o nouă cerere fără alt startForeground): doar textul se schimbă.
            current.listenOnly && !listenOnly -> {
                teardown(sendEnded = false)
                CallNotifications.updateListening(this, CallNotifications.listening(this, false, stopIntent(this)))
                begin(listenOnly = false, unknownNumber = unknownNumber)
            }
            else -> current.unknownNumber = current.unknownNumber || unknownNumber
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        teardown(sendEnded = true)
        scope.cancel()
        if (active?.get() === this) active = null
        super.onDestroy()
    }

    private fun begin(listenOnly: Boolean, unknownNumber: Boolean) {
        val current = ListenSession(listenOnly, unknownNumber)
        session = current
        runningState.value = true
        CallAlerts.newCall()
        current.modeWatcher.start()
        current.callSeen = current.modeWatcher.inCall
        Log.i(TAG, "Pornesc ascultarea (doar primește=$listenOnly, număr necunoscut=$unknownNumber)")
        scope.launch {
            if (Session.token() == null) {
                Log.w(TAG, "Telefonul nu e în familie; nu am cu cine vorbi")
                CallNotifications.postProblem(this@CallListenService, "Deschide întâi Vatra și intră în familie.")
                stopListening()
                return@launch
            }
            if (session !== current) return@launch
            current.socket.connect()
            // Butonul „Ascultă apelul” deschide microfonul imediat; la un număr necunoscut așteptăm preluarea.
            if (!listenOnly && (!unknownNumber || current.modeWatcher.inCall)) startAudio(current)
        }
        if (!listenOnly && !current.callSeen) main.postDelayed(noCallTimeout, NO_CALL_TIMEOUT_MS)
    }

    private fun onAudioMode(previous: Int, mode: Int) {
        val current = session ?: return
        when {
            CallModeWatcher.isCallMode(mode) -> {
                current.callSeen = true
                main.removeCallbacks(noCallTimeout)
                if (!current.listenOnly && current.streamer == null) startAudio(current)
            }
            mode == AudioManager.MODE_RINGTONE -> current.callSeen = true
            mode == AudioManager.MODE_NORMAL && current.callSeen -> {
                Log.i(TAG, "Apelul s-a încheiat (${CallModeWatcher.modeName(previous)} → NORMAL)")
                stopListening()
            }
        }
    }

    private fun startAudio(current: ListenSession) {
        if (current.streamer != null || session !== current) return
        current.streamer = AudioStreamer(
            context = this,
            onFrame = { buffer, length -> current.socket.sendAudio(buffer, length) },
            onFailure = {
                main.post {
                    CallNotifications.postProblem(this, "Nu pot folosi microfonul. Verifică permisiunea Microfon.")
                    stopListening()
                }
            },
        ).also { it.start() }
    }

    /** Din VatraAccessibilityService, pe firul principal. O singură dată pe apel, doar în timpul apelului. */
    private fun onBankingApp(): Boolean {
        val current = session ?: return false
        if (current.listenOnly || current.bankingReported || !current.modeWatcher.inCall) return false
        current.bankingReported = current.socket.send(WsAppForeground())
        if (current.bankingReported) Log.i(TAG, "Am trimis app_foreground (banking)")
        return current.bankingReported
    }

    /** Din CallAlerts (firul principal): „Îl cunosc, nu e fraudă”. Merge și în modul doar-primește. */
    private fun onCorrection(): Boolean {
        val current = session ?: return false
        val sent = current.socket.send(WsCorrection())
        Log.i(TAG, if (sent) "Am trimis correction" else "Corecția nu a putut pleca (conexiune închisă)")
        return sent
    }

    private fun enterForeground(listenOnly: Boolean): Boolean {
        val notification = CallNotifications.listening(this, listenOnly, stopIntent(this))
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    CallNotifications.LISTENING_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(CallNotifications.LISTENING_ID, notification)
            }
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Sistemul nu permite microfonul din fundal (${e.javaClass.simpleName})")
            satisfyForegroundRequirement(notification)
            false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Sistemul nu permite pornirea din fundal (${e.javaClass.simpleName})")
            false
        }
    }

    /**
     * Android 14+: un serviciu pornit cu startForegroundService care se oprește fără un startForeground
     * reușit închide aplicația („did not then call startForeground”). Tipul shortService nu cere permisiuni
     * și nici acces la microfon, deci trece; serviciul se oprește imediat după.
     */
    private fun satisfyForegroundRequirement(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            startForeground(CallNotifications.LISTENING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Nici serviciul scurt nu a pornit (${e.javaClass.simpleName})")
        }
    }

    /** Eliberează microfonul și conexiunea; [sendEnded] trimite `call_ended` (doar cu microfon). */
    private fun teardown(sendEnded: Boolean) {
        val current = session ?: return
        session = null
        runningState.value = false
        main.removeCallbacks(noCallTimeout)
        current.streamer?.stop()
        current.streamer = null
        current.modeWatcher.stop()
        if (sendEnded && !current.listenOnly && !current.callEndedSent) {
            current.callEndedSent = current.socket.send(WsCallEnded())
        }
        current.socket.close()
        Log.i(TAG, "Ascultarea s-a oprit")
    }

    private fun stopListening() {
        teardown(sendEnded = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "VatraCallListen"
        private const val ACTION_STOP = "ro.vatra.action.STOP_LISTENING"
        private const val EXTRA_LISTEN_ONLY = "listen_only"
        private const val EXTRA_UNKNOWN_NUMBER = "unknown_number"
        private const val NO_CALL_TIMEOUT_MS = 120_000L

        @Volatile
        private var active: WeakReference<CallListenService>? = null

        /** Butonul „Ascultă apelul”: microfon imediat, `call_started` cu `unknown_number=false`. */
        fun start(context: Context) = launch(context, listenOnly = false, unknownNumber = false)

        /** Apel primit de la un număr care nu e în agendă (CallScreeningService): `unknown_number=true`. */
        fun startForUnknownCall(context: Context) = launch(context, listenOnly = false, unknownNumber = true)

        /** Fără microfon: trimite `listen` și doar primește avertizările. */
        fun startListenOnly(context: Context) = launch(context, listenOnly = true, unknownNumber = false)

        fun stop(context: Context) {
            context.stopService(Intent(context, CallListenService::class.java))
        }

        private val runningState = MutableStateFlow(false)

        /**
         * Adevărat cât rulează o ascultare (cu sau fără microfon), oricum ar fi pornit (butonul, un număr
         * necunoscut) și oricum s-ar fi oprit (sfârșitul apelului, „Oprește” din notificare, fără apel 2 min).
         */
        val running: StateFlow<Boolean> = runningState.asStateFlow()

        /** Adevărat cât rulează o ascultare (cu sau fără microfon). */
        val isRunning: Boolean get() = active?.get()?.session != null

        /**
         * Din VatraAccessibilityService (firul principal): o aplicație bancară a venit în prim-plan.
         * Trimite `app_foreground` doar dacă e un apel activ cu microfon; numele aplicației nu pleacă.
         */
        internal fun reportBankingAppForeground(): Boolean = active?.get()?.onBankingApp() ?: false

        /**
         * Din CallAlerts (firul principal): omul a apăsat „Îl cunosc, nu e fraudă”. Trimite `correction`
         * pe conexiunea ascultării curente; false dacă nu rulează nicio ascultare sau conexiunea e închisă.
         */
        internal fun reportCorrection(): Boolean = active?.get()?.onCorrection() ?: false

        private fun stopIntent(context: Context) =
            Intent(context, CallListenService::class.java).setAction(ACTION_STOP)

        private fun launch(context: Context, listenOnly: Boolean, unknownNumber: Boolean) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "RECORD_AUDIO nu e acordată; ascultarea nu pornește")
                return
            }
            val intent = Intent(context, CallListenService::class.java)
                .putExtra(EXTRA_LISTEN_ONLY, listenOnly)
                .putExtra(EXTRA_UNKNOWN_NUMBER, unknownNumber)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // Android 12+: pornirea din fundal poate fi refuzată; atingerea notificării e permisă.
                Log.w(TAG, "Pornirea din fundal a fost refuzată; arăt notificarea „Atinge aici”")
                CallNotifications.postListenPrompt(context, intent)
            }
        }
    }
}
