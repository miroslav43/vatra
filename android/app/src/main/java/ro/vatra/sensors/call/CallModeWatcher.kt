package ro.vatra.sensors.call

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * Începutul și sfârșitul apelului din modul AudioManager, fără nicio permisiune (android-facts C5, spike S1):
 * pe API 31+ cu addOnModeChangedListener, plus o citire la 1 s ca plasă de siguranță (spike-ul a arătat
 * că trebuie verificat dacă ascultătorul ratează schimbări); sub API 31 doar citirea la 1 s.
 *
 * Totul rulează pe firul principal; [onChange] primește (modul anterior, modul nou).
 */
internal class CallModeWatcher(
    context: Context,
    private val onChange: (previous: Int, current: Int) -> Unit,
) {
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)
    private val executor = context.mainExecutor
    private val handler = Handler(Looper.getMainLooper())
    private var listener: Any? = null
    private var running = false

    var mode: Int = audioManager?.mode ?: AudioManager.MODE_NORMAL
        private set

    val inCall: Boolean get() = isCallMode(mode)

    private val poll = object : Runnable {
        override fun run() {
            audioManager?.let { update(it.mode) }
            if (running) handler.postDelayed(this, POLL_MS)
        }
    }

    fun start() {
        val am = audioManager ?: run {
            Log.e(TAG, "AudioManager indisponibil; sfârșitul apelului nu poate fi detectat")
            return
        }
        if (running) return
        running = true
        mode = am.mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listener = Api31.add(am, executor) { update(it) }
        }
        handler.postDelayed(poll, POLL_MS)
        Log.i(TAG, "Urmăresc modul audio, inițial ${modeName(mode)}")
    }

    fun stop() {
        running = false
        handler.removeCallbacks(poll)
        val am = audioManager
        val registered = listener
        if (am != null && registered != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31.remove(am, registered)
        }
        listener = null
    }

    private fun update(newMode: Int) {
        if (!running || newMode == mode) return
        val previous = mode
        mode = newMode
        Log.i(TAG, "Mod audio: ${modeName(previous)} → ${modeName(newMode)}")
        onChange(previous, newMode)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object Api31 {
        fun add(am: AudioManager, executor: java.util.concurrent.Executor, onMode: (Int) -> Unit): Any {
            val listener = AudioManager.OnModeChangedListener { onMode(it) }
            am.addOnModeChangedListener(executor, listener)
            return listener
        }

        fun remove(am: AudioManager, listener: Any) {
            (listener as? AudioManager.OnModeChangedListener)?.let(am::removeOnModeChangedListener)
        }
    }

    companion object {
        private const val TAG = "VatraCallMode"
        private const val POLL_MS = 1_000L

        // Constantele din API 30/33, scrise explicit ca să compileze și să ruleze pe minSdk 29.
        private const val MODE_CALL_SCREENING = 4
        private const val MODE_CALL_REDIRECT = 5
        private const val MODE_COMMUNICATION_REDIRECT = 6

        fun isCallMode(mode: Int): Boolean =
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == MODE_CALL_SCREENING ||
                mode == MODE_CALL_REDIRECT ||
                mode == MODE_COMMUNICATION_REDIRECT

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
    }
}
