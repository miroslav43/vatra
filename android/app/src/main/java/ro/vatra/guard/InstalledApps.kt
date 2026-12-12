package ro.vatra.guard

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import ro.vatra.core.model.InstalledApp
import ro.vatra.core.model.MAX_REPORTED_APPS

/**
 * Aplicațiile cu icoană de pe telefon, fără Vatra. Doar ele se văd din manifest (`queries`): restul, adică piesele
 * ascunse ale telefonului, nu spun nimic despre copil și nu se citesc.
 */
internal object InstalledApps {
    private const val TAG = "VatraGuard"
    private const val MAX_TITLE = 100
    private const val MAX_PACKAGE = 200

    /** Numele de pachet pe care le primește serverul; unul greșit ar respinge tot raportul. */
    private val PACKAGE = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")

    /** null dacă lista nu s-a putut citi. O listă goală ar spune serverului că totul a fost dezinstalat. */
    fun read(context: Context): List<InstalledApp>? {
        val manager = context.packageManager
        val icons = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = try {
            manager.queryIntentActivities(icons, 0)
                .mapNotNull { it.activityInfo?.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != context.packageName && isReportable(it.packageName) }
                .map { InstalledApp(it.packageName, title(manager, it), system = isSystem(it)) }
        } catch (e: RuntimeException) {
            // Lista vine de la alt proces, care poate cădea sau poate răspunde prea mult pentru o singură citire.
            Log.w(TAG, "Lista aplicațiilor nu poate fi citită (${e.javaClass.simpleName})")
            return null
        }
        if (apps.isEmpty()) return null
        // La un telefon foarte plin, întâi cele puse de om.
        return apps.sortedWith(compareBy({ it.system }, { it.title })).take(MAX_REPORTED_APPS)
    }

    fun isSystem(app: ApplicationInfo): Boolean = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0

    private fun isReportable(name: String): Boolean = name.length <= MAX_PACKAGE && PACKAGE.matches(name)

    private fun title(manager: PackageManager, app: ApplicationInfo): String {
        val label = app.loadLabel(manager).toString().trim().ifBlank { app.packageName }.take(MAX_TITLE)
        // Un emoji tăiat în două nu e un text valid.
        return if (label.last().isHighSurrogate()) label.dropLast(1).ifEmpty { app.packageName.take(MAX_TITLE) } else label
    }
}
