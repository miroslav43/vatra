package ro.vatra.app.onboarding

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import ro.vatra.R
import ro.vatra.sensors.call.VatraAccessibilityService
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.HeroIcon
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.ScreenTitle
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.StepHeader
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraProtection"
private const val PROTECTION_STEPS = 3

/**
 * „Pornește protecția la apeluri”, în trei pași, fiecare cu „Mai târziu”:
 *  0. microfonul (RECORD_AUDIO), cerut dinainte pentru pornirea din fundal;
 *  1. serviciul de accesibilitate (Settings.ACTION_ACCESSIBILITY_SETTINGS; omul îl pornește singur);
 *  2. rolul de filtrare a apelurilor (RoleManager.ROLE_CALL_SCREENING; dialogul sistemului).
 * Folosit în onboarding-ul bunicii și din ecranul ei principal, dacă a ales „Mai târziu”.
 */
@Composable
fun ProtectionSetup(onFinished: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    when (page) {
        0 -> MicrophonePage(onNext = { page = 1 })
        1 -> AccessibilityPage(onNext = { page = 2 })
        else -> CallScreeningPage(onNext = onFinished)
    }
}

/** Scheletul unui pas: unde ești, despre ce e vorba, explicația și butoanele ([actions]). */
@Composable
internal fun ProtectionPage(
    step: Int,
    @DrawableRes icon: Int,
    title: String,
    text: String,
    actions: @Composable ColumnScope.() -> Unit,
) {
    VatraScreen(title = null) {
        SecondaryText("Pornește protecția la apeluri, împreună cu omul de sprijin.")
        StepHeader(step, PROTECTION_STEPS)
        HeroIcon(icon)
        ScreenTitle(title)
        Text(text, style = MaterialTheme.typography.bodyLarge)
        actions()
    }
}

/**
 * Microfonul trebuie permis dinainte: când sună un număr necunoscut, CallListenService pornește
 * din fundal și nu mai poate cere permisiunea atunci.
 */
@Composable
private fun MicrophonePage(onNext: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(isMicrophoneGranted(context)) }
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        refused = !ok
        Log.i(TAG, "Microfonul: ${if (ok) "permis" else "refuzat"}")
    }
    ProtectionPage(
        step = 1,
        icon = R.drawable.ic_hearing,
        title = "Microfonul",
        text = "Vatra ascultă doar în timpul unui apel de la un număr necunoscut, ca să te avertizeze. " +
            "Sunetul nu se salvează nicăieri.",
    ) {
        if (granted) {
            MessageBox("Este permis.", MessageKind.SUCCESS)
            BigButton(text = "Mai departe", onClick = onNext)
        } else {
            if (refused) MessageBox("Nu s-a permis. Poți încerca din nou oricând.", MessageKind.ERROR)
            BigButton(text = "Permite microfonul", onClick = { request.launch(Manifest.permission.RECORD_AUDIO) })
            SmallLink("Mai târziu", onClick = onNext)
        }
    }
}

fun isMicrophoneGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
private fun AccessibilityPage(onNext: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    var error by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        enabled = isAccessibilityEnabled(context)
        onPauseOrDispose { }
    }

    ProtectionPage(
        step = 2,
        icon = R.drawable.ic_shield,
        title = "Ajutor în timpul apelului",
        text = "Vatra vede doar ce aplicație e deschisă în timpul unui apel și te avertizează dacă ceva pare a fi " +
            "o fraudă. Nu citește ecranul și nu apasă nimic în locul tău.",
    ) {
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
            SmallLink("Mai târziu", onClick = onNext)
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

    ProtectionPage(
        step = 3,
        icon = R.drawable.ic_call,
        title = "Numere necunoscute",
        text = "Vatra află doar dacă te sună un număr care nu e în agendă. Apelul trece mereu: Vatra nu blochează " +
            "niciun apel.",
    ) {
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
            SmallLink("Mai târziu", onClick = onNext)
        }
    }
}

/** Serviciul de accesibilitate pentru apeluri e pornit? Cel pentru Chrome, de pe telefonul copilului, nu contează. */
fun isAccessibilityEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any {
            val service = it.resolveInfo?.serviceInfo
            service?.packageName == context.packageName && service?.name == VatraAccessibilityService::class.java.name
        }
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
    isMicrophoneGranted(context) && isAccessibilityEnabled(context) && isCallScreeningHeld(context)
