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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import ro.vatra.app.Routes
import ro.vatra.app.onboarding.ProtectionSetup
import ro.vatra.app.onboarding.isCallProtectionReady
import ro.vatra.sensors.call.CallListenService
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

/**
 * Ecranul bunicii: un mesaj mare și butonul roșu „Ajutor acum”. Dedesubt, „Ascultă apelul”
 * (CallListenService, banda D) și intrările mici „Ce se trimite despre mine” și „Jurnal”.
 */
@Composable
fun ElderHomeScreen(nav: NavController) {
    val context = LocalContext.current
    var showProtection by rememberSaveable { mutableStateOf(false) }
    var protectionReady by remember { mutableStateOf(true) }
    var listening by rememberSaveable { mutableStateOf(false) }
    var listenMessage by remember { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        protectionReady = isCallProtectionReady(context)
        onPauseOrDispose { }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            CallListenService.start(context)
            listening = true
        }
        listenMessage = if (granted) LISTENING_TEXT else NO_MIC_TEXT
    }

    if (showProtection) {
        BackHandler { showProtection = false }
        ProtectionSetup(onFinished = { showProtection = false })
        return
    }

    VatraScreen(title = null) {
        Text("Ești protejată", style = MaterialTheme.typography.displaySmall)
        Text("Dacă ceva nu e în regulă, apasă butonul roșu.", style = MaterialTheme.typography.bodyLarge)
        HelpNowButton(onClick = { nav.navigate(Routes.helpNow) { launchSingleTop = true } })

        if (listening) {
            SecondaryButton(text = "Oprește ascultarea", onClick = {
                CallListenService.stop(context)
                listening = false
                listenMessage = null
            })
        } else {
            BigButton(text = "Ascultă apelul", color = VatraColors.Calm, onClick = {
                if (hasMicPermission(context)) {
                    CallListenService.start(context)
                    listening = true
                    listenMessage = LISTENING_TEXT
                } else {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            })
        }
        listenMessage?.let { MessageBox(it, if (it == NO_MIC_TEXT) MessageKind.ERROR else MessageKind.INFO) }

        if (!protectionReady) SmallLink("Pornește protecția la apeluri", onClick = { showProtection = true })
        SmallLink("Ce se trimite despre mine", onClick = { nav.navigate(Routes.consents) })
        SmallLink("Jurnal", onClick = { nav.navigate(Routes.journal) })
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
