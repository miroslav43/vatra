package ro.vatra.ui.elder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import ro.vatra.ui.connection.ConnectionSuggestion
import ro.vatra.ui.connection.FamilySignalsSection
import ro.vatra.app.Routes
import ro.vatra.app.onboarding.ProtectionSetup
import ro.vatra.app.onboarding.isCallProtectionReady
import ro.vatra.core.Session
import ro.vatra.sensors.call.CallListenService
import ro.vatra.ui.plans.PlansHomeCard
import ro.vatra.ui.settings.AccountReminderCard
import ro.vatra.ui.settings.rememberNeedsAccount

/** Dacă sesiunea nu are numele (nu ar trebui), titlul rămâne la feminin, ca în demo. */
private const val DEFAULT_ELDER_NAME = "Bunica"

/**
 * Ecranul bunicii: logica (microfonul, ascultarea, protecția la apeluri). Aspectul e în [ElderHomeContent].
 */
@Composable
fun ElderHomeScreen(nav: NavController) {
    val context = LocalContext.current
    var showProtection by rememberSaveable { mutableStateOf(false) }
    var protectionReady by remember { mutableStateOf(true) }
    // Starea vine din serviciu: se oprește singur la sfârșitul apelului sau din notificare.
    val listening by CallListenService.running.collectAsState()
    var micDenied by remember { mutableStateOf(false) }

    var hasHelpers by remember { mutableStateOf(true) }
    // Numele decide forma titlului („Ești protejată” / „Ești protejat”); fără nume, ca înainte.
    var myName by remember { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        protectionReady = isCallProtectionReady(context)
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        myName = Session.member()?.displayName ?: DEFAULT_ELDER_NAME
        hasHelpers = Session.helpers().isNotEmpty()
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) CallListenService.start(context)
        micDenied = !granted
    }

    if (showProtection) {
        BackHandler { showProtection = false }
        ProtectionSetup(onFinished = { showProtection = false })
        return
    }

    val needsAccount = rememberNeedsAccount()
    ElderHomeContent(
        state = ElderHomeState(
            name = myName,
            hasHelpers = hasHelpers,
            listening = listening,
            micDenied = micDenied && !listening,
            protectionReady = protectionReady,
        ),
        actions = ElderHomeActions(
            onHelpNow = { HelpNowLauncher.open(nav) },
            onChooseHelpers = { nav.navigate(Routes.helpers) },
            onListen = {
                if (hasMicPermission(context)) {
                    micDenied = false
                    CallListenService.start(context)
                } else {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onStopListening = { CallListenService.stop(context) },
            onCheckMessage = { nav.navigate(Routes.check) },
            // Fără HelpNowLauncher: ecranul arată contactele, dar nu trimite nicio cerere.
            onCallSomeone = { nav.navigate(Routes.helpNow) },
            onSettings = { nav.navigate(Routes.settings) },
            onProtection = { showProtection = true },
        ),
        notices = {
            // A intrat cu un cod, înainte de conturi: fără cont, la un telefon nou nu mai poate intra.
            if (needsAccount) AccountReminderCard(onOpen = { nav.navigate(Routes.account) })
            ConnectionSuggestion()  // agentul Legătură: doar pentru omul de pe acest telefon
            FamilySignalsSection()  // propunerile „ar vrea să vorbiți” și rezumatele primite
            PlansHomeCard(nav)
        },
    )
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
