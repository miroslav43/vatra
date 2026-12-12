package ro.vatra.sensors.share

import ro.vatra.core.model.Role
import ro.vatra.core.Session
import androidx.compose.runtime.produceState
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ro.vatra.sensors.call.CallAlertScreen
import ro.vatra.sensors.call.CallAlerts
import ro.vatra.ui.theme.VatraTheme

/**
 * „Partajează” → „Verifică cu Vatra” (F2): ACTION_SEND cu text/plain sau cu o imagine.
 * Imaginea se citește cu ML Kit pe telefon și nu pleacă nicăieri; textul merge la `POST /companion/check`
 * (tăiat la CHECK_TEXT_MAX_LENGTH), iar fără server la analizorul de pe telefon. Cu setarea „Verific mesajele
 * doar pe telefon”, textul nu pleacă deloc. Vezi [ShareViewModel].
 *
 * Un link YouTube singur, partajat de tutorele unui copil, arată întâi „Aprobă pentru …” (ShareForKidsScreen), cu
 * „Verifică mesajul” la îndemână. Un mesaj care conține și un astfel de link se verifică întâi, iar aprobarea e un
 * buton sub rezultat. Fără copii, totul e ca mai sus.
 *
 * Tot aici, cu acțiunea internă CallAlerts.ACTION_SHOW, ecranul de rezervă al avertizării din apel
 * (când serviciul de accesibilitate nu e conectat). Avertizarea se citește din memorie (CallAlerts.current),
 * nu din intent, deci o altă aplicație nu poate afișa un text străin în Vatra.
 */
class ShareActivity : ComponentActivity() {

    private val viewModel: ShareViewModel by viewModels()
    private var shareMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.action == CallAlerts.ACTION_SHOW) showCallAlert() else showShare()
    }

    /**
     * Un rezultat nu rămâne în fundal după ce omul pleacă din el (spre Telefon sau Acasă): o partajare nouă,
     * lansată cu FLAG_ACTIVITY_NEW_TASK, ar aduce în față rezultatul VECHI în loc să verifice mesajul nou
     * (văzut pe emulator). Cererea de părere e deja în coada locală, deci nu se pierde nimic.
     * Ecranul stins și rotirea nu închid rezultatul.
     */
    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (shareMode && !isChangingConfigurations && screenOn) finish()
    }

    private fun showShare() {
        shareMode = true
        viewModel.start(parseInput(intent))
        setContent { Screen { ShareContent() } }
    }

    private fun showCallAlert() {
        setShowWhenLocked(true)
        setContent {
            Screen {
                val alert by CallAlerts.current.collectAsStateWithLifecycle()
                val current = alert
                if (current == null) {
                    LaunchedEffect(Unit) { finish() }
                } else {
                    CallAlertScreen(
                        alert = current,
                        onPrimary = { CallAlerts.perform(this, current) },
                        onSkip = { CallAlerts.dismiss(this) },
                        onCorrect = { CallAlerts.correct(this) },
                    )
                }
            }
        }
    }

    @Composable
    private fun Screen(content: @Composable () -> Unit) {
        // Același aspect ca în aplicație: la bunică, text și butoane mari. Până se citește rolul, varianta mare.
        val role by produceState(initialValue = Role.ELDER) { value = Session.member()?.role ?: Role.ADULT }
        VatraTheme(role) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) { content() }
            }
        }
    }

    @Composable
    private fun ShareContent() {
        val state by viewModel.state.collectAsStateWithLifecycle()
        when (val current = state) {
            ShareUiState.Working -> WorkingScreen()
            ShareUiState.NoSession -> MessageScreen(
                title = "Deschide întâi Vatra și intră în familie",
                body = "Ca să verific mesaje, telefonul trebuie să facă parte din familie. " +
                    "Deschide Vatra și scrie codul de invitație.",
                primaryLabel = "Deschide Vatra",
                onPrimary = ::openApp,
                secondaryLabel = "Închide",
                onSecondary = ::finish,
            )
            is ShareUiState.Failed -> MessageScreen(
                title = "Nu am putut verifica mesajul",
                body = current.message,
                primaryLabel = "Închide",
                onPrimary = ::finish,
            )
            is ShareUiState.ForKids -> ShareForKidsScreen(
                state = current,
                onCheckMessage = viewModel::checkMessage,
                onClose = ::finish,
            )
            is ShareUiState.Done -> CheckResultScreen(
                outcome = current.outcome,
                helperName = current.helperName,
                help = current.help,
                onCallSomeone = ::callSomeone,
                onAskOpinion = viewModel::askOpinion,
                onSkip = ::finish,
                approveLabel = current.forKids?.let { approveLabel(it.kids) },
                onApprove = viewModel::showApproval,
            )
        }
    }

    /** „Sun pe cineva cunoscut”: ACTION_DIAL către primul om de sprijin (numărul salvat pe telefon). */
    private fun callSomeone() {
        lifecycleScope.launch {
            if (!HelperActions.dialFirstHelper(this@ShareActivity)) {
                Toast.makeText(this@ShareActivity, "Nu am găsit aplicația de telefon.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let(::startActivity)
        finish()
    }

    private fun parseInput(intent: Intent?): ShareInput? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty()
        val clip = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        return if (type.startsWith("image/")) {
            // Unele aplicații pun imaginea doar în ClipData (acolo se aplică și permisiunea de citire).
            (IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: clip?.uri)
                ?.let(ShareInput::Image)
        } else {
            (intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: clip?.text)?.toString()?.let(ShareInput::Text)
        }
    }
}
