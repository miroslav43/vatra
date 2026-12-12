package ro.vatra.sensors.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Citește microfonul pe un fir separat: AudioRecord 16 kHz, mono, PCM16 (s16le), cadre de ~100 ms.
 * Fiecare cadru merge la [onFrame] și este suprascris de următorul: sunetul nu se salvează nicăieri.
 * În loguri apar doar sursa, starea și dacă sistemul ne dă liniște (isClientSilenced), niciodată sunet.
 *
 * Sursa: VOICE_RECOGNITION întâi (android-facts C1: singura care primește sunet în apel pentru o aplicație
 * cu serviciu de accesibilitate pornit), apoi lista de rezervă din spike-ul S1, folosită doar dacă sursa
 * nu poate fi deschisă. Ordinea se schimbă aici după rezultatul S1 pe telefonul de demo.
 */
internal class AudioStreamer(
    private val context: Context,
    private val onFrame: (buffer: ByteArray, length: Int) -> Unit,
    private val onFailure: () -> Unit,
) {
    @Volatile
    private var running = false

    fun start() {
        if (running) return
        running = true
        Thread(::run, "VatraCallAudio").start()
    }

    /** Firul se oprește la următorul cadru și eliberează microfonul. */
    fun stop() {
        running = false
    }

    private fun run() {
        val opened = AUDIO_SOURCES.firstNotNullOfOrNull { source -> if (running) open(source) else null }
        if (opened == null) {
            if (running) {
                Log.e(TAG, "Nicio sursă audio nu a putut fi pornită")
                onFailure()
            }
            return
        }
        val (record, sourceName) = opened
        Log.i(TAG, "Ascult cu sursa $sourceName, ${record.sampleRate} Hz")
        var failed = false
        try {
            readLoop(record)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Citirea microfonului s-a oprit (${e.javaClass.simpleName})")
            failed = true
        } finally {
            runCatching { record.stop() }
            record.release()
            Log.i(TAG, "Microfonul a fost eliberat")
        }
        if (failed && running) onFailure()
    }

    private fun readLoop(record: AudioRecord) {
        val buffer = ByteArray(FRAME_BYTES)
        var frames = 0L
        var silenced: Boolean? = null
        while (running) {
            val count = fill(record, buffer)
            check(count >= 0) { "AudioRecord.read a întors $count" }
            if (count > 0) onFrame(buffer, count)
            frames++
            if (frames % FRAMES_PER_SECOND == 0L) {
                val now = record.activeRecordingConfiguration?.isClientSilenced
                if (now != silenced) {
                    Log.i(TAG, "Sistemul ne dă liniște (isClientSilenced) = $now")
                    silenced = now
                }
            }
        }
    }

    /** Umple un cadru de 100 ms; întoarce numărul de octeți sau codul de eroare al AudioRecord. */
    private fun fill(record: AudioRecord, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size && running) {
            val read = record.read(buffer, offset, buffer.size - offset)
            if (read < 0) return read
            if (read == 0) break
            offset += read
        }
        return offset
    }

    /** Creează și pornește AudioRecord pe [source]; null dacă nu merge (se trece la următoarea sursă). */
    private fun open(source: Int): Pair<AudioRecord, String>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Lipsește permisiunea RECORD_AUDIO")
            return null
        }
        val name = sourceName(source)
        val record = try {
            build(source)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "Sursa $name nu e suportată")
            return null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Sursa $name a refuzat formatul")
            return null
        } catch (e: SecurityException) {
            Log.w(TAG, "Sursa $name: acces refuzat")
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "Sursa $name nu s-a inițializat")
            record.release()
            return null
        }
        return try {
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "nu a pornit" }
            record to name
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Sursa $name nu a pornit înregistrarea")
            record.release()
            null
        }
    }

    @Throws(SecurityException::class)
    private fun build(source: Int): AudioRecord {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding)
        require(minBuffer > 0) { "getMinBufferSize a întors $minBuffer" }
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(channel)
            .setEncoding(encoding)
            .build()
        val builder = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer, FRAME_BYTES * BUFFER_FRAMES))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setContext(context)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("RECORD_AUDIO")
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "VatraCallAudio"
        const val SAMPLE_RATE = 16_000
        private const val FRAME_MS = 100
        private const val BYTES_PER_SAMPLE = 2
        private const val FRAMES_PER_SECOND = 1_000L / FRAME_MS
        private const val BUFFER_FRAMES = 4
        const val FRAME_BYTES = SAMPLE_RATE / (1_000 / FRAME_MS) * BYTES_PER_SAMPLE

        /** Ordinea surselor: VOICE_RECOGNITION implicit, apoi rezervele din spike-ul S1. */
        val AUDIO_SOURCES: List<Int> = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.CAMCORDER,
        )

        fun sourceName(source: Int): String = when (source) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
            MediaRecorder.AudioSource.MIC -> "MIC"
            MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
            MediaRecorder.AudioSource.UNPROCESSED -> "UNPROCESSED"
            MediaRecorder.AudioSource.CAMCORDER -> "CAMCORDER"
            else -> "sursa $source"
        }
    }
}
