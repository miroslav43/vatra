package ro.vatra.guard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.Log

/**
 * Ce nu se oprește niciodată pe telefonul copilului, orice ar spune serverul: fără telefon, mesaje sau setări copilul nu
 * mai poate cere ajutor, iar fără ecranul de pornire telefonul nu mai merge deloc. Se calculează aici, fiindcă doar
 * telefonul știe ce aplicație de apel sau ce tastatură folosește.
 */
internal object ProtectedApps {
    private const val TAG = "VatraGuard"
    private const val SYSTEM_UI = "com.android.systemui"

    /** Piesele telefonului și ferestrele în care se instalează o aplicație sau se dă o permisiune, pe mai multe mărci. */
    private val ALWAYS = setOf(
        "android",
        SYSTEM_UI,
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.emergency",
        "com.google.android.gms",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.samsung.android.permissioncontroller",
        "com.miui.securitycenter",
    )

    fun find(context: Context): Set<String> {
        val found = HashSet(ALWAYS)
        found.add(context.packageName)
        found.addAll(homes(context))
        val chosen = listOfNotNull(
            ask { handler(context, Intent(Settings.ACTION_SETTINGS))?.packageName },
            ask { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage },
            ask { Telephony.Sms.getDefaultSmsPackage(context) },
            ask { keyboard(context) },
            // Ceasul și camera, doar cele venite cu telefonul: un joc se poate da drept ele.
            ask { handler(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))?.takeIf(InstalledApps::isSystem)?.packageName },
            ask { handler(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE))?.takeIf(InstalledApps::isSystem)?.packageName },
        )
        found.addAll(chosen)
        return found
    }

    /** Ce nu se numără la minute: ecranul de pornire, bara telefonului și Vatra. Acolo nu se „folosește” nimic. */
    fun notCounted(context: Context): Set<String> = homes(context) + SYSTEM_UI + context.packageName

    /** Ecranul de pornire ales și cele venite cu telefonul, pe care omul le poate alege oricând. */
    private fun homes(context: Context): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val chosen = ask { handler(context, home)?.packageName }
        val own = try {
            context.packageManager.queryIntentActivities(home, 0)
                .mapNotNull { it.activityInfo?.applicationInfo }
                .filter(InstalledApps::isSystem)
                .map { it.packageName }
        } catch (e: SecurityException) {
            Log.w(TAG, "Ecranele de pornire nu pot fi citite (${e.javaClass.simpleName})")
            emptyList()
        }
        return own.toSet() + setOfNotNull(chosen)
    }

    private fun handler(context: Context, intent: Intent) =
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.applicationInfo

    private fun keyboard(context: Context): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)
            ?.packageName

    /** Un telefon poate refuza o întrebare sau poate să nu aibă deloc partea de apeluri; celelalte răspunsuri rămân. */
    private fun ask(question: () -> String?): String? = try {
        question()
    } catch (e: SecurityException) {
        Log.w(TAG, "O aplicație de protejat nu poate fi aflată (${e.javaClass.simpleName})")
        null
    } catch (e: UnsupportedOperationException) {
        Log.w(TAG, "O aplicație de protejat nu poate fi aflată (${e.javaClass.simpleName})")
        null
    }
}
