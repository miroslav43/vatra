package ro.vatra.guard

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import ro.vatra.core.model.PhonePermissions
import ro.vatra.guard.messages.MessageGuardService
import ro.vatra.guard.search.ChromeSearch
import ro.vatra.shield.ShieldController

/** Ce se pornește de om, din setările telefonului. Android nu lasă aplicația să le ceară printr-o fereastră. */
enum class GuardPermission { USAGE, OVERLAY, MESSAGES, SEARCH }

/**
 * Permisiunile telefonului copilului: ce e pornit acum și pagina din setări unde se pornește fiecare. Starea se citește
 * de fiecare dată din telefon, fiindcă se poate schimba oricând din setări, fără ca aplicația să afle.
 */
object GuardPermissions {
    private const val TAG = "VatraGuard"

    /** De la Android 13, o aplicație instalată din fișier are „setări restricționate”. */
    val mayBeRestricted: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** Mesajele se cer doar dacă un tutore a pornit verificarea lor, iar Chrome doar dacă o cere serverul. */
    fun needed(messagesEnabled: Boolean, searchEnabled: Boolean): List<GuardPermission> = buildList {
        add(GuardPermission.USAGE)
        add(GuardPermission.OVERLAY)
        if (messagesEnabled) add(GuardPermission.MESSAGES)
        if (searchEnabled) add(GuardPermission.SEARCH)
    }

    fun snapshot(context: Context) = PhonePermissions(
        usage = usage(context),
        overlay = overlay(context),
        messages = messages(context),
        shield = ShieldController.running.value,
        search = ChromeSearch.hasAccess(context),
    )

    fun isOn(permissions: PhonePermissions, permission: GuardPermission): Boolean = when (permission) {
        GuardPermission.USAGE -> permissions.usage
        GuardPermission.OVERLAY -> permissions.overlay
        GuardPermission.MESSAGES -> permissions.messages
        GuardPermission.SEARCH -> permissions.search
    }

    fun usage(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return when (ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT ->
                context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
    }

    fun overlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    private fun messages(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(listener(context)) == true

    /**
     * Deschide pagina din setări, dintr-un ecran ([context] e activitatea): „Înapoi” revine în Vatra.
     * @return false dacă telefonul nu are nici pagina potrivită, nici una apropiată.
     */
    fun open(context: Context, permission: GuardPermission): Boolean =
        openFirst(context, pages(context, permission) + appPage(context) + Intent(Settings.ACTION_SETTINGS))

    /** Pagina aplicației Vatra din setări, unde se permit setările restricționate. */
    fun openAppPage(context: Context): Boolean =
        openFirst(context, listOf(appPage(context), Intent(Settings.ACTION_SETTINGS)))

    /** De la pagina cea mai apropiată la cea mai generală: nu toate mărcile le au pe toate. */
    private fun pages(context: Context, permission: GuardPermission): List<Intent> {
        val vatra = Uri.fromParts("package", context.packageName, null)
        return when (permission) {
            GuardPermission.USAGE -> listOf(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, vatra),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            )
            GuardPermission.OVERLAY -> listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, vatra),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            )
            GuardPermission.MESSAGES -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        listener(context).flattenToString(),
                    )
                } else {
                    null
                },
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            )
            GuardPermission.SEARCH -> listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun appPage(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    private fun listener(context: Context) = ComponentName(context, MessageGuardService::class.java)

    private fun openFirst(context: Context, pages: List<Intent>): Boolean = pages.any { page ->
        try {
            context.startActivity(page)
            true
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "O pagină din setări lipsește pe telefonul acesta (${e.javaClass.simpleName})")
            false
        } catch (e: SecurityException) {
            Log.i(TAG, "O pagină din setări nu se poate deschide (${e.javaClass.simpleName})")
            false
        }
    }
}
