package ro.vatra.spike

import android.media.AudioDeviceInfo
import android.media.MediaRecorder

/** Sursele audio încercate în spike. */
enum class AudioSourceOption(val id: Int) {
    VOICE_RECOGNITION(MediaRecorder.AudioSource.VOICE_RECOGNITION),
    MIC(MediaRecorder.AudioSource.MIC),
    VOICE_COMMUNICATION(MediaRecorder.AudioSource.VOICE_COMMUNICATION),
    UNPROCESSED(MediaRecorder.AudioSource.UNPROCESSED),
    CAMCORDER(MediaRecorder.AudioSource.CAMCORDER);

    companion object {
        fun fromName(name: String?): AudioSourceOption =
            entries.firstOrNull { it.name == name } ?: VOICE_RECOGNITION

        fun nameOfId(id: Int): String =
            entries.firstOrNull { it.id == id }?.name ?: "sursa $id"
    }
}

/** De unde pornește înregistrarea. */
enum class RecordingHost(val label: String) {
    SERVICE("serviciu"),
    ACCESSIBILITY("accesibilitate"),
}

/** Rezultatul citit pe ultimele 3 secunde. */
enum class Verdict(val label: String) {
    MEASURING("se măsoară"),
    SOUND("SUNET"),
    SILENCE("LINIȘTE"),
}

object DeviceNames {
    private val names = mapOf(
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE to "BUILTIN_EARPIECE",
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "BUILTIN_SPEAKER",
        AudioDeviceInfo.TYPE_BUILTIN_MIC to "BUILTIN_MIC",
        AudioDeviceInfo.TYPE_TELEPHONY to "TELEPHONY",
        AudioDeviceInfo.TYPE_WIRED_HEADSET to "WIRED_HEADSET",
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES to "WIRED_HEADPHONES",
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO to "BLUETOOTH_SCO",
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "BLUETOOTH_A2DP",
        AudioDeviceInfo.TYPE_USB_HEADSET to "USB_HEADSET",
    )

    fun of(type: Int?): String = when (type) {
        null -> "necunoscut"
        else -> names[type] ?: "tip $type"
    }
}
