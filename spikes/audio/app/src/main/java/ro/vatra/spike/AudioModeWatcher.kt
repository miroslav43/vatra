package ro.vatra.spike

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Întrebarea 3: detectăm începutul și sfârșitul apelului fără permisiuni, din modul AudioManager.
 * API 31+: addOnModeChangedListener (plus un polling de control, care raportează doar ce scapă listenerului).
 * Sub API 31: polling la 1 s pe audioManager.mode.
 */
object AudioModeWatcher {
    private const val POLL_MS = 1_000L

    @Volatile
    private var currentMode: Int = AudioManager.MODE_NORMAL

    @Volatile
    private var audioManager: AudioManager? = null

    private val handler = Handler(Looper.getMainLooper())

    fun start(context: Context) {
        if (audioManager != null) return
        val am = context.getSystemService(AudioManager::class.java) ?: run {
            SpikeLog.error("AudioManager indisponibil, nu pot urmări modul audio")
            return
        }
        audioManager = am
        currentMode = am.mode
        val useListener = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val method = if (useListener) "addOnModeChangedListener + polling de control" else "polling la 1 s"
        SpikeLog.event("mod audio inițial: ${modeName(currentMode)} (metodă: $method)")
        if (useListener) {
            am.addOnModeChangedListener(context.mainExecutor) { mode -> onMode(mode, "listener") }
        }
        schedulePolling(am, reportAsMissed = useListener)
    }

    fun currentModeName(): String = modeName(currentMode)

    fun speakerDescription(): String {
        val am = audioManager ?: return "?"
        @Suppress("DEPRECATION")
        val legacy = if (am.isSpeakerphoneOn) "da" else "nu"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return legacy
        val device = am.communicationDevice?.type
        val viaDevice = if (device == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) "da" else "nu"
        return if (legacy == viaDevice) legacy else "$legacy/$viaDevice (${DeviceNames.of(device)})"
    }

    private fun schedulePolling(am: AudioManager, reportAsMissed: Boolean) {
        val tick = object : Runnable {
            override fun run() {
                val mode = am.mode
                if (mode != currentMode) {
                    onMode(mode, if (reportAsMissed) "polling (listenerul nu a anunțat)" else "polling")
                }
                handler.postDelayed(this, POLL_MS)
            }
        }
        handler.postDelayed(tick, POLL_MS)
    }

    @Synchronized
    private fun onMode(mode: Int, origin: String) {
        val previous = currentMode
        if (mode == previous) return
        currentMode = mode
        SpikeLog.event(
            "mod audio: ${modeName(previous)} → ${modeName(mode)}${interpret(previous, mode)}; " +
                "difuzor=${speakerDescription()}; sursa: $origin",
        )
    }

    private fun interpret(previous: Int, mode: Int): String = when {
        mode == AudioManager.MODE_RINGTONE -> " (sună)"
        isCallMode(mode) && !isCallMode(previous) -> " (ÎNCEPUT DE APEL)"
        mode == AudioManager.MODE_NORMAL && isCallMode(previous) -> " (SFÂRȘIT DE APEL)"
        mode == AudioManager.MODE_NORMAL && previous == AudioManager.MODE_RINGTONE -> " (apel respins sau pierdut)"
        else -> ""
    }

    private fun isCallMode(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == MODE_CALL_SCREENING

    fun modeName(mode: Int): String = when (mode) {
        AudioManager.MODE_NORMAL -> "NORMAL"
        AudioManager.MODE_RINGTONE -> "RINGTONE"
        AudioManager.MODE_IN_CALL -> "IN_CALL"
        AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
        MODE_CALL_SCREENING -> "CALL_SCREENING"
        MODE_CALL_REDIRECT -> "CALL_REDIRECT"
        MODE_COMMUNICATION_REDIRECT -> "COMMUNICATION_REDIRECT"
        else -> "mod $mode"
    }

    // Constantele din API 30/33, scrise explicit ca să compileze și să ruleze și pe minSdk 29.
    private const val MODE_CALL_SCREENING = 4
    private const val MODE_CALL_REDIRECT = 5
    private const val MODE_COMMUNICATION_REDIRECT = 6
}
