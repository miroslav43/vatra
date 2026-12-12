package ro.vatra.spike

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Starea comună a procesului, citită de contoare pentru context în jurnal. */
object SpikeState {
    @Volatile
    var uiOnTop: Boolean = false
}

/**
 * Registrul înregistrărilor active, câte una pentru fiecare pereche (gazdă, sursă).
 * Ultima stare a fiecărei înregistrări rămâne afișată și după oprire, ca rezultatul să poată fi citit.
 */
object Recorders {
    private data class Key(val host: RecordingHost, val source: AudioSourceOption)

    private val runIds = AtomicLong(0)
    private val meters = ConcurrentHashMap<Key, LevelMeter>()
    private val snapshots = ConcurrentHashMap<Key, LevelSnapshot>()

    fun start(context: Context, host: RecordingHost, source: AudioSourceOption): Boolean {
        val key = Key(host, source)
        val label = "[${host.label}] ${source.name}"
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            SpikeLog.event("$label: lipsește permisiunea RECORD_AUDIO, nu pornesc")
            return false
        }
        if (meters.containsKey(key)) {
            SpikeLog.event("$label: rulează deja")
            return false
        }
        val initial = LevelSnapshot.initial(runIds.incrementAndGet(), host, source)
        val meter = LevelMeter(
            context = context,
            initial = initial,
            onUpdate = { update -> publish(key, update) },
            onFinished = { finished -> meters.remove(key, finished) },
        )
        meters[key] = meter
        snapshots[key] = initial
        meter.start()
        return true
    }

    fun stopHost(host: RecordingHost) {
        meters.keys.filter { it.host == host }.forEach { key -> meters.remove(key)?.stop() }
    }

    fun stopAll() {
        meters.keys.toList().forEach { key -> meters.remove(key)?.stop() }
    }

    fun isActive(host: RecordingHost): Boolean = meters.keys.any { it.host == host }

    fun snapshots(): List<LevelSnapshot> =
        snapshots.values.sortedWith(compareBy({ it.host.ordinal }, { it.source.ordinal }))

    fun clearStopped() {
        snapshots.entries.removeIf { !it.value.active }
    }

    /** O înregistrare veche, încă în curs de oprire, nu suprascrie una nouă pe aceeași pereche. */
    private fun publish(key: Key, update: LevelSnapshot) {
        snapshots.compute(key) { _, old -> if (old == null || update.runId >= old.runId) update else old }
    }
}
