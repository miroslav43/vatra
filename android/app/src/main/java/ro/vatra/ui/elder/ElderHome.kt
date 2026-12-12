package ro.vatra.ui.elder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.plans.PlansHomeCard
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.HelpNowButton
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

private const val LISTENING_TEXT = "Ascult apelul. Pune telefonul pe difuzor."
private const val NO_MIC_TEXT = "Fără microfon nu pot asculta apelul. Îl poți permite din setările telefonului."

/** Dacă sesiunea nu are numele (nu ar trebui), titlul rămâne la feminin, ca în demo. */
private const val DEFAULT_ELDER_NAME = "Bunica"

/**
 * Ecranul bunicii: un mesaj mare și butonul roșu „Ajutor acum”. Dedesubt, „Ascultă apelul”
 * (CallListenService, banda D) și intrările mici „Ce se trimite despre mine” și „Jurnal”.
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

    VatraScreen(title = null) {
        myName?.let { Text(RomanianNames.youAreProtected(it), style = MaterialTheme.typography.displaySmall) }
        Text("Dacă ceva nu e în regulă, apasă butonul roșu.", style = MaterialTheme.typography.bodyLarge)
        HelpNowButton(onClick = { HelpNowLauncher.open(nav) })
        if (!hasHelpers) {
            MessageBox("Nu ai ales încă oamenii tăi de sprijin. Fără ei, cererea de ajutor nu are cui să plece.", MessageKind.INFO)
            BigButton(text = "Alege oamenii de sprijin", color = VatraColors.Calm, onClick = { nav.navigate(Routes.helpers) })
        }
        if (listening) {
            SecondaryButton(text = "Oprește ascultarea", onClick = { CallListenService.stop(context) })
        } else {
            BigButton(text = "Ascultă apelul", color = VatraColors.Calm, onClick = {
                if (hasMicPermission(context)) {
                    micDenied = false
                    CallListenService.start(context)
                } else {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            })
        }
        when {
            listening -> MessageBox(LISTENING_TEXT, MessageKind.INFO)
            micDenied -> MessageBox(NO_MIC_TEXT, MessageKind.ERROR)
        }

        // Sub „Ascultă apelul”, ca butonul de apel să nu fie împins în jos de carduri.
        ConnectionSuggestion()  // agentul Legătură: doar pentru omul de pe acest telefon
        FamilySignalsSection()  // propunerile „ar vrea să vorbiți” și rezumatele primite
        PlansHomeCard(nav)

        if (!protectionReady) SmallLink("Pornește protecția la apeluri", onClick = { showProtection = true })
        SmallLink("Oamenii mei de sprijin", onClick = { nav.navigate(Routes.helpers) })
        SmallLink("Familia mea", onClick = { nav.navigate(Routes.family) })
        SmallLink("Planurile noastre", onClick = { nav.navigate(Routes.plans) })
        SmallLink("Când pot fi anunțat", onClick = { nav.navigate(Routes.availability) })
        SmallLink("Ce se trimite despre mine", onClick = { nav.navigate(Routes.consents) })
        SmallLink("Jurnal", onClick = { nav.navigate(Routes.journal) })
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
