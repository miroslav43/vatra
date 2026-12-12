package ro.vatra.spike

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Parametrii măsurării. Sunetul nu se păstrează: din fiecare fereastră rămâne doar nivelul. */
object Levels {
    const val SAMPLE_RATE = 16_000
    const val WINDOW_MS = 100
    const val WINDOW_SAMPLES = SAMPLE_RATE * WINDOW_MS / 1000
    const val FLOOR_DBFS = -120.0
    const val SILENCE_DBFS = -80.0

    /** 30 de ferestre de 100 ms = 3 s; „liniște” = toate sub -80 dBFS. */
    const val RECENT_WINDOWS = 30
    const val WINDOWS_PER_SECOND = 1000 / WINDOW_MS

    private const val FULL_SCALE = 32768.0

    fun rmsDbfs(samples: ShortArray, count: Int): Double {
        if (count <= 0) return FLOOR_DBFS
        var sumSquares = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSquares += s * s
        }
        val rms = sqrt(sumSquares / count)
        if (rms <= 0.0) return FLOOR_DBFS
        return max(FLOOR_DBFS, 20.0 * log10(rms / FULL_SCALE))
    }

    fun allZero(samples: ShortArray, count: Int): Boolean {
        for (i in 0 until count) {
            if (samples[i].toInt() != 0) return false
        }
        return true
    }
}

/** Starea imutabilă a unei înregistrări; fiecare fereastră produce o copie nouă. */
data class LevelSnapshot(
    val runId: Long,
    val host: RecordingHost,
    val source: AudioSourceOption,
    val active: Boolean,
    val startedAtWallMs: Long,
    val currentDbfs: Double,
    val recentDbfs: List<Double>,
    val silentSinceElapsedMs: Long?,
    val windows: Long,
    val zeroWindows: Long,
    val clientSilenced: Boolean?,
    val reportedVerdict: Verdict?,
    val error: String?,
) {
    val label: String get() = "[${host.label}] ${source.name}"

    val maxRecentDbfs: Double get() = recentDbfs.maxOrNull() ?: Levels.FLOOR_DBFS

    val maxLastSecondDbfs: Double
        get() = recentDbfs.takeLast(Levels.WINDOWS_PER_SECOND).maxOrNull() ?: Levels.FLOOR_DBFS

    val verdict: Verdict
        get() = when {
            recentDbfs.size < Levels.RECENT_WINDOWS -> Verdict.MEASURING
            maxRecentDbfs < Levels.SILENCE_DBFS -> Verdict.SILENCE
            else -> Verdict.SOUND
        }

    fun next(dbfs: Double, allZero: Boolean, nowElapsedMs: Long): LevelSnapshot = copy(
        currentDbfs = dbfs,
        recentDbfs = (recentDbfs + dbfs).takeLast(Levels.RECENT_WINDOWS),
        silentSinceElapsedMs = if (dbfs < Levels.SILENCE_DBFS) silentSinceElapsedMs ?: nowElapsedMs else null,
        windows = windows + 1,
        zeroWindows = zeroWindows + if (allZero) 1 else 0,
    )

    companion object {
        fun initial(runId: Long, host: RecordingHost, source: AudioSourceOption) = LevelSnapshot(
            runId = runId,
            host = host,
            source = source,
            active = true,
            startedAtWallMs = System.currentTimeMillis(),
            currentDbfs = Levels.FLOOR_DBFS,
            recentDbfs = emptyList(),
            silentSinceElapsedMs = null,
            windows = 0,
            zeroWindows = 0,
            clientSilenced = null,
            reportedVerdict = null,
            error = null,
        )
    }
}
