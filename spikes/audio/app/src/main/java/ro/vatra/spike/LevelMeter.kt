package ro.vatra.spike

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build
import android.os.SystemClock
import java.util.Locale

/**
 * Citește microfonul pe un fir separat: AudioRecord 16 kHz, mono, PCM16, ferestre de 100 ms.
 * Din fiecare fereastră rămâne doar nivelul RMS (dBFS); eșantioanele se suprascriu imediat.
 */
class LevelMeter(
    private val context: Context,
    initial: LevelSnapshot,
    private val onUpdate: (LevelSnapshot) -> Unit,
    private val onFinished: (LevelMeter) -> Unit,
) {
    @Volatile
    private var running = false

    @Volatile
    private var latest: LevelSnapshot = initial

    private val label = initial.label

    fun start() {
        running = true
        Thread(::run, "VatraSpike-${latest.host.name}-${latest.source.name}").start()
    }

    fun stop() {
        running = false
    }

    private fun run() {
        val record = try {
            createRecord()
        } catch (e: Exception) {
            SpikeLog.error("$label: AudioRecord nu a putut fi creat", e)
            finish(e.message ?: e.javaClass.simpleName)
            return
        }
        var failure: String? = null
        try {
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "startRecording nu a pornit (recordingState=${record.recordingState})"
            }
            SpikeLog.event("$label: înregistrare pornită (${describeRecord(record)})")
            readLoop(record)
        } catch (e: Exception) {
            SpikeLog.error("$label: înregistrarea s-a oprit cu eroare", e)
            failure = e.message ?: e.javaClass.simpleName
        } finally {
            runCatching { record.stop() }
            record.release()
            SpikeLog.event("$label: înregistrare oprită după ${latest.windows} ferestre")
            finish(failure)
        }
    }

    private fun finish(error: String?) {
        latest = latest.copy(active = false, error = error ?: latest.error)
        onUpdate(latest)
        onFinished(this)
    }

    @SuppressLint("MissingPermission") // verificată în Recorders.start înainte de a crea contorul
    private fun createRecord(): AudioRecord {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuffer = AudioRecord.getMinBufferSize(Levels.SAMPLE_RATE, channel, encoding)
        require(minBuffer > 0) { "getMinBufferSize a întors $minBuffer" }
        val format = AudioFormat.Builder()
            .setSampleRate(Levels.SAMPLE_RATE)
            .setChannelMask(channel)
            .setEncoding(encoding)
            .build()
        val builder = AudioRecord.Builder()
            .setAudioSource(latest.source.id)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer, Levels.WINDOW_SAMPLES * BYTES_PER_SAMPLE * 4))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setContext(context)
        }
        val record = builder.build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord neinițializat (state=${record.state})")
        }
        return record
    }

    private fun readLoop(record: AudioRecord) {
        val buffer = ShortArray(Levels.WINDOW_SAMPLES)
        while (running) {
            val count = fillWindow(record, buffer)
            check(count >= 0) { "AudioRecord.read a întors $count" }
            val now = SystemClock.elapsedRealtime()
            var snapshot = latest.next(Levels.rmsDbfs(buffer, count), Levels.allZero(buffer, count), now)
            if (snapshot.windows % Levels.WINDOWS_PER_SECOND == 0L) {
                snapshot = onSecond(record, snapshot)
            }
            latest = snapshot
            onUpdate(snapshot)
        }
    }

    /** Umple o fereastră de 100 ms; întoarce numărul de eșantioane sau codul de eroare. */
    private fun fillWindow(record: AudioRecord, buffer: ShortArray): Int {
        var offset = 0
        while (offset < buffer.size && running) {
            val read = record.read(buffer, offset, buffer.size - offset)
            if (read < 0) return read
            if (read == 0) break
            offset += read
        }
        return offset
    }

    /** O dată pe secundă: starea „silenced” raportată de sistem, linia de logcat, tranzițiile. */
    private fun onSecond(record: AudioRecord, snapshot: LevelSnapshot): LevelSnapshot {
        val config = record.activeRecordingConfiguration
        val silenced = config?.isClientSilenced
        if (silenced != snapshot.clientSilenced) {
            val details = config?.let {
                "sursă cerută=${AudioSourceOption.nameOfId(it.clientAudioSource)}, " +
                    "sursă efectivă=${AudioSourceOption.nameOfId(it.audioSource)}, " +
                    "dispozitiv=${DeviceNames.of(it.audioDevice?.type)}"
            } ?: "configurația activă nu e disponibilă"
            SpikeLog.event("$label: silenced (sistem) = ${yesNo(silenced)}; $details")
        }
        val verdict = snapshot.verdict
        if (verdict != Verdict.MEASURING && verdict != snapshot.reportedVerdict) {
            SpikeLog.event("$label: ${verdict.label} (max 3 s ${fmt(snapshot.maxRecentDbfs)} dBFS, ${situation()})")
        }
        SpikeLog.info(
            "nivel $label: acum ${fmt(snapshot.currentDbfs)} dBFS, max 1 s ${fmt(snapshot.maxLastSecondDbfs)}, " +
                "max 3 s ${fmt(snapshot.maxRecentDbfs)}, verdict=${verdict.label}, silenced=${yesNo(silenced)}, " +
                "ferestre zero=${snapshot.zeroWindows}/${snapshot.windows}, ${situation()}",
        )
        val reported = if (verdict == Verdict.MEASURING) snapshot.reportedVerdict else verdict
        return snapshot.copy(clientSilenced = silenced, reportedVerdict = reported)
    }

    private fun situation(): String =
        "mod=${AudioModeWatcher.currentModeName()}, difuzor=${AudioModeWatcher.speakerDescription()}, " +
            "UI în față=${yesNo(SpikeState.uiOnTop)}"

    private fun describeRecord(record: AudioRecord): String =
        "sursă=${AudioSourceOption.nameOfId(record.audioSource)}, ${record.sampleRate} Hz, " +
            "buffer=${record.bufferSizeInFrames} cadre, dispozitiv=${DeviceNames.of(record.routedDevice?.type)}, " +
            situation()

    companion object {
        private const val BYTES_PER_SAMPLE = 2

        fun fmt(dbfs: Double): String = String.format(Locale.ROOT, "%.1f", dbfs)

        fun yesNo(value: Boolean?): String = when (value) {
            true -> "da"
            false -> "nu"
            null -> "?"
        }
    }
}
