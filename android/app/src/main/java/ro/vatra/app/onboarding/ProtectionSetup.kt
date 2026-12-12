package ro.vatra.app.onboarding

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraProtection"
private const val PROTECTION_TITLE = "Pornește protecția la apeluri"
private const val TOGETHER_HINT = "O pornești împreună cu omul de sprijin."

/**
 * „Pornește protecția la apeluri”, în doi pași, fiecare cu „Mai târziu”:
 *  1. serviciul de accesibilitate (Settings.ACTION_ACCESSIBILITY_SETTINGS; omul îl pornește singur);
 *  2. rolul de filtrare a apelurilor (RoleManager.ROLE_CALL_SCREENING; dialogul sistemului).
 * Folosit în onboarding-ul bunicii și din ecranul ei principal, dacă a ales „Mai târziu”.
 */
@Composable
fun ProtectionSetup(onFinished: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    if (page == 0) {
        AccessibilityPage(onNext = { page = 1 })
    } else {
        CallScreeningPage(onNext = onFinished)
    }
}

@Composable
private fun AccessibilityPage(onNext: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    var error by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        enabled = isAccessibilityEnabled(context)
        onPauseOrDispose { }
    }

    VatraScreen(title = PROTECTION_TITLE) {
        Text("Pasul 1 din 2: ajutor în timpul apelului", style = MaterialTheme.typography.titleMedium)
        Text(
            "$TOGETHER_HINT Vatra vede doar ce aplicație e deschisă în timpul unui apel și te avertizează " +
                "dacă ceva pare a fi o fraudă. Nu citește ecranul și nu apasă nimic în locul tău.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (enabled) {
            MessageBox("Este pornit.", MessageKind.SUCCESS)
            BigButton(text = "Mai departe", onClick = onNext)
        } else {
            Text(
                "În setări, alege „Vatra · ajutor în timpul apelului” și pornește-l.",
                style = MaterialTheme.typography.bodyLarge,
            )
            error?.let { MessageBox(it, MessageKind.ERROR) }
            BigButton(text = "Deschide setările", onClick = {
                error = if (openAccessibilitySettings(context)) null else "Nu pot deschide setările pe acest telefon."
            })
            SecondaryButton(text = "Mai târziu", onClick = onNext)
        }
    }
}

@Composable
private fun CallScreeningPage(onNext: () -> Unit) {
    val context = LocalContext.current
    var held by remember { mutableStateOf(isCallScreeningHeld(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    val requestRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        held = isCallScreeningHeld(context)
        message = if (held) null else "Nu s-a pornit. Poți încerca din nou oricând."
        Log.i(TAG, "Filtrarea apelurilor: ${if (held) "pornită" else "nepornită"}")
    }

    VatraScreen(title = PROTECTION_TITLE) {
        Text("Pasul 2 din 2: numere necunoscute", style = MaterialTheme.typography.titleMedium)
        Text(
            "$TOGETHER_HINT Vatra află doar dacă te sună un număr care nu e în agendă. " +
                "Apelul trece mereu: Vatra nu blochează niciun apel.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (held) {
            MessageBox("Este pornit.", MessageKind.SUCCESS)
            BigButton(text = "Gata", onClick = onNext)
        } else {
            message?.let { MessageBox(it, MessageKind.ERROR) }
            BigButton(text = "Pornește", onClick = {
                val intent = callScreeningRequestIntent(context)
                if (intent == null) {
                    message = "Telefonul acesta nu permite pornirea de aici."
                } else {
                    try {
                        requestRole.launch(intent)
                    } catch (e: ActivityNotFoundException) {
                        Log.w(TAG, "Dialogul de rol lipsește (${e.javaClass.simpleName})")
                        message = "Telefonul acesta nu permite pornirea de aici."
                    }
                }
            })
            SecondaryButton(text = "Mai târziu", onClick = onNext)
        }
    }
}

/** Serviciul nostru de accesibilitate e pornit? (singurul serviciu de accesibilitate al aplicației) */
fun isAccessibilityEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }
}

/** Vatra are rolul de filtrare a apelurilor? */
fun isCallScreeningHeld(context: Context): Boolean {
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}

private fun callScreeningRequestIntent(context: Context): Intent? {
    val manager = context.getSystemService(RoleManager::class.java) ?: return null
    if (!manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) return null
    return manager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
}

private fun openAccessibilitySettings(context: Context): Boolean = try {
    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    true
} catch (e: ActivityNotFoundException) {
    Log.w(TAG, "Setările de accesibilitate lipsesc (${e.javaClass.simpleName})")
    false
}

/** Protecția la apeluri e pornită complet (ambii pași)? */
fun isCallProtectionReady(context: Context): Boolean =
    isAccessibilityEnabled(context) && isCallScreeningHeld(context)
