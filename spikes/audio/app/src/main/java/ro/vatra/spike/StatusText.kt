package ro.vatra.spike

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Textele afișate în UI, construite din starea curentă (fără efecte secundare). */
object StatusText {
    private const val MAX_EVENTS_SHOWN = 30

    fun status(context: Context): String = listOf(
        "Telefon: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Microfon: ${permission(context, Manifest.permission.RECORD_AUDIO)}",
        "Notificări: ${notifications(context)}",
        "Accesibilitate: activată în setări=${yesNo(isA11yEnabled(context))}, " +
            "serviciu conectat=${yesNo(VatraAccessibilityService.instance != null)}",
        "Rol filtrare apeluri: ${roleState(context)}",
        "Mod audio: ${AudioModeWatcher.currentModeName()} · difuzor: ${AudioModeWatcher.speakerDescription()}",
        "UNPROCESSED declarat ca suportat: ${unprocessedSupport(context)}",
    ).joinToString("\n")

    fun levels(): String {
        val all = Recorders.snapshots()
        if (all.isEmpty()) return "Nicio înregistrare pornită."
        val now = SystemClock.elapsedRealtime()
        return all.joinToString("\n\n") { level(it, now) }
    }

    fun events(): String {
        val events = SpikeLog.recentEvents()
        if (events.isEmpty()) return "Niciun eveniment încă."
        return events.take(MAX_EVENTS_SHOWN).joinToString("\n")
    }

    private fun level(s: LevelSnapshot, nowElapsed: Long): String {
        val state = when {
            s.error != null -> "OPRIT CU EROARE: ${s.error}"
            s.active -> "ACTIV"
            else -> "oprit (ultima valoare)"
        }
        val silentFor = s.silentSinceElapsedMs?.let { " · sub -80 de ${(nowElapsed - it) / 1000} s" }.orEmpty()
        val started = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(s.startedAtWallMs))
        return "${s.label}  $state\n" +
            "  acum ${LevelMeter.fmt(s.currentDbfs)} dBFS · max 3 s ${LevelMeter.fmt(s.maxRecentDbfs)} · " +
            "verdict: ${s.verdict.label}$silentFor\n" +
            "  silenced (sistem): ${yesNo(s.clientSilenced)} · ferestre ${s.windows} (zero: ${s.zeroWindows}) · " +
            "pornit la $started"
    }

    private fun permission(context: Context, name: String): String =
        if (context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) "acordat" else "NEACORDAT"

    private fun notifications(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            "nu se cere (sub Android 13)"
        }

    fun isA11yEnabled(context: Context): Boolean {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            it.resolveInfo?.serviceInfo?.let { info ->
                info.packageName == context.packageName && info.name == VatraAccessibilityService::class.java.name
            } == true
        }
    }

    private fun roleState(context: Context): String {
        val roles = context.getSystemService(RoleManager::class.java) ?: return "RoleManager indisponibil"
        return when {
            !roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) -> "rolul NU e disponibil pe acest telefon"
            roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) -> "DEȚINUT"
            else -> "nedeținut"
        }
    }

    private fun unprocessedSupport(context: Context): String {
        val am = context.getSystemService(AudioManager::class.java) ?: return "?"
        return am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) ?: "nedeclarat"
    }

    private fun yesNo(value: Boolean?): String = LevelMeter.yesNo(value)
}
