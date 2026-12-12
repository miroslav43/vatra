package ro.vatra.ui.minor

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.ui.connection.ConnectionSuggestion
import ro.vatra.ui.connection.FamilySignalsSection
import ro.vatra.app.Routes
import ro.vatra.core.Session
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.shield.ShieldController
import ro.vatra.shield.ShieldStats
import ro.vatra.ui.elder.HelpNowLauncher
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.kids.rememberHasNoHelpers
import ro.vatra.ui.plans.PlansHomeCard

private const val TAG = "VatraMinor"
private const val CONSENT_REFUSED = "Fără acordul pentru VPN, scutul nu poate porni. Apasă din nou și alege „OK”."

/**
 * Ecranul minorului: logica scutului (dialogul de acord pentru VPN, pornirea, erorile). Aspectul e în
 * [MinorHomeContent]; familia, planurile și setările sunt în meniul de jos (app/Shell.kt).
 *
 * La minori scutul e mereu activ: dacă acordul pentru VPN există deja, ecranul îl pornește singur.
 *
 * Dacă un tutore a pornit zona copilului ([KidZone]), întâi apare informarea, textele spun ce vede tutorele și
 * apare „Ce știe Vatra despre mine”, iar [PhoneSetupScreen] explică permisiunile. Fără zonă, ecranul e cel dintotdeauna.
 */
@Composable
fun MinorHomeScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = rememberKidZone()
    var noticeLater by rememberSaveable { mutableStateOf(false) }
    val phone = rememberPhoneSetup(zone)
    var phoneOpen by rememberSaveable { mutableStateOf(false) }
    val running by ShieldController.running.collectAsStateWithLifecycle()
    val startError by ShieldController.lastError.collectAsStateWithLifecycle()
    val blockedFlow = remember(context) { ShieldStats.observeToday(context.applicationContext) }
    val blockedToday by blockedFlow.collectAsStateWithLifecycle(initialValue = 0)
    var helpsSomeone by remember { mutableStateOf(false) }
    var myName by remember { mutableStateOf<String?>(null) }
    var consentError by remember { mutableStateOf<String?>(null) }
    var privateDnsStrict by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        myName = Session.member()?.displayName
        helpsSomeone = Session.supported().isNotEmpty()
        if (!ShieldController.running.value && prepareVpnIntent(context).isPrepared) ShieldController.start(context)
        // Altcineva (ex. bunica) l-a putut alege om de sprijin după ce a intrat în familie.
        loadFamily()
        helpsSomeone = Session.supported().isNotEmpty()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        privateDnsStrict = isPrivateDnsStrict(context)
        scope.launch { KidZone.refresh(context) }
    }

    val vpnConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            consentError = null
            ShieldController.start(context)
        } else {
            consentError = CONSENT_REFUSED
        }
    }
    val askVpnConsent: () -> Unit = {
        val prepared = prepareVpnIntent(context)
        when {
            prepared.error != null -> consentError = prepared.error
            prepared.intent == null -> ShieldController.start(context)
            else -> vpnConsent.launch(prepared.intent)
        }
    }
    // Notificările (Android 13+) se cer înainte de VPN; scutul pornește oricum, cu sau fără ele.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askVpnConsent()
    }
    val onStart: () -> Unit = {
        if (needsNotificationPermission(context)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            askVpnConsent()
        }
    }

    if (zone != null && !zone.noticeSeen && !noticeLater) {
        KidNoticeScreen(zone, onLater = { noticeLater = true }, onHelp = { HelpNowLauncher.open(nav) })
        return
    }
    if (phone != null && phoneOpen) {
        PhoneSetupScreen(phone, onBack = { phoneOpen = false })
        return
    }

    MinorHomeContent(
        state = MinorHomeState(
            name = myName,
            running = running,
            blockedToday = blockedToday,
            zone = zone,
            helpsSomeone = helpsSomeone,
            error = (consentError ?: startError).takeIf { !running },
            privateDnsStrict = privateDnsStrict,
            phone = phone,
            noHelpers = rememberHasNoHelpers(),
        ),
        actions = MinorHomeActions(
            onStartShield = onStart,
            onHelpNow = { HelpNowLauncher.open(nav) },
            onCheckMessage = { nav.navigate(Routes.check) },
            onReadNotice = { noticeLater = false },
            onRequests = { nav.navigate(Routes.helperInbox) },
            onAboutMe = { nav.navigate(Routes.kidAbout) },
            onPhoneSetup = { phoneOpen = true },
            onChooseHelpers = { nav.navigate(Routes.helpers) },
        ),
        notices = {
            ConnectionSuggestion()  // agentul Legătură: doar pentru omul de pe acest telefon
            FamilySignalsSection()  // propunerile „ar vrea să vorbiți” și rezumatele primite
            PlansHomeCard(nav)
        },
    )
}

/** Zona copilului, cum o știe telefonul; null = nu e pornită. Se schimbă singură după informare. */
@Composable
internal fun rememberKidZone(): KidZoneInfo? {
    val context = LocalContext.current
    val flow = remember(context) { KidZone.observe(context) }
    return flow.collectAsStateWithLifecycle(initialValue = null).value
}

/** Rezultatul lui VpnService.prepare: intent-ul de acord (null = acordul există) sau o eroare. */
private class VpnPrepare(val intent: Intent?, val error: String?) {
    val isPrepared: Boolean get() = intent == null && error == null
}

private fun prepareVpnIntent(context: Context): VpnPrepare = try {
    VpnPrepare(ShieldController.prepareIntent(context), null)
} catch (e: IllegalStateException) {
    Log.e(TAG, "VpnService.prepare a eșuat", e)
    VpnPrepare(null, "Telefonul nu poate deschide acum dialogul pentru VPN. Încearcă din nou.")
}

private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
