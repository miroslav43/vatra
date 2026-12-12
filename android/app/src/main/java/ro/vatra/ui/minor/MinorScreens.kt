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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ro.vatra.ui.connection.ConnectionSuggestion
import ro.vatra.ui.connection.FamilySignalsSection
import ro.vatra.app.Routes
import ro.vatra.core.Session
import ro.vatra.core.model.APPEAL_REASON_MAX_LENGTH
import ro.vatra.core.model.AppealRequest
import ro.vatra.core.model.isValidDomain
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.shield.ShieldController
import ro.vatra.shield.ShieldStats
import ro.vatra.shield.ShieldTexts
import ro.vatra.ui.elder.HelpNowLauncher
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.plans.PlansHomeCard
import ro.vatra.ui.theme.VatraDimens

private const val TAG = "VatraMinor"
private const val CONSENT_REFUSED = "Fără acordul pentru VPN, scutul nu poate porni. Apasă din nou și alege „OK”."

/**
 * Ecranul minorului: starea scutului și pornirea lui (dialogul de acord pentru VPN), contorul de azi,
 * „Ajutor acum”, „Cererile de ajutor” (doar dacă minorul ajută pe cineva, ca Andrei pe bunica), „Jurnal”,
 * „Ce se trimite despre mine” (consimțămintele).
 *
 * La minori scutul e mereu activ: dacă acordul pentru VPN există deja, ecranul îl pornește singur.
 *
 * Dacă un tutore a pornit zona copilului ([KidZone]), întâi apare informarea, textele spun ce vede tutorele și
 * apare „Ce știe Vatra despre mine”. Fără zonă, ecranul e cel dintotdeauna.
 */
@Composable
fun MinorHomeScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = rememberKidZone()
    var noticeLater by rememberSaveable { mutableStateOf(false) }
    val running by ShieldController.running.collectAsStateWithLifecycle()
    val startError by ShieldController.lastError.collectAsStateWithLifecycle()
    val blockedFlow = remember(context) { ShieldStats.observeToday(context.applicationContext) }
    val blockedToday by blockedFlow.collectAsStateWithLifecycle(initialValue = 0)
    var helpsSomeone by remember { mutableStateOf(false) }
    var consentError by remember { mutableStateOf<String?>(null) }
    var privateDnsStrict by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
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

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text("Scutul", style = MaterialTheme.typography.headlineMedium)
        if (zone != null && !zone.noticeSeen) BigButton("Citește ce vede tutorele", onClick = { noticeLater = false })
        ShieldCard(running = running, onStart = onStart)
        if (!running) (consentError ?: startError)?.let { ErrorCard(it) }
        if (privateDnsStrict) PrivateDnsWarning()
        Text(
            "Scutul blochează site-urile de pariuri și pentru adulți. " + KidZoneTexts.home(zone),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(ShieldTexts.blockedToday(blockedToday), style = MaterialTheme.typography.titleMedium)
        BigButton("Ajutor acum", onClick = { HelpNowLauncher.open(nav) })
        ConnectionSuggestion()  // agentul Legătură: doar pentru omul de pe acest telefon
        FamilySignalsSection()  // propunerile „ar vrea să vorbiți” și rezumatele primite
        if (helpsSomeone) BigOutlinedButton("Cererile de ajutor", onClick = { nav.navigate(Routes.helperInbox) })
        PlansHomeCard(nav)
        if (zone != null) BigOutlinedButton("Ce știe Vatra despre mine", onClick = { nav.navigate(Routes.kidAbout) })
        BigOutlinedButton("Scutul și pe laptop", onClick = { nav.navigate(Routes.familyDns) })
        BigOutlinedButton("Familia mea", onClick = { nav.navigate(Routes.family) })
        BigOutlinedButton("Planurile noastre", onClick = { nav.navigate(Routes.plans) })
        BigOutlinedButton("Oamenii mei de sprijin", onClick = { nav.navigate(Routes.helpers) })
        BigOutlinedButton("Când pot fi anunțat", onClick = { nav.navigate(Routes.availability) })
        BigOutlinedButton("Jurnal", onClick = { nav.navigate(Routes.journal) })
        BigOutlinedButton("Ce se trimite despre mine", onClick = { nav.navigate(Routes.consents) })
    }
}

/**
 * Ecranul de blocare: categoria, de ce, și „Cred că e o greșeală” (`POST /shield/appeals`).
 * Domeniul se vede doar aici, pe telefonul minorului; spre tutore pleacă doar în zona copilului, după informare
 * (BlockedReports), iar textul o spune.
 *
 * @param category valoarea din JSON (Category.wire), ex. "gambling".
 */
@Composable
fun BlockScreen(nav: NavController, domain: String, category: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val zone = rememberKidZone()
    val canAppeal = remember(domain) { isValidDomain(domain) }
    var reason by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { KidZone.refresh(context) }

    val sendAppeal: () -> Unit = {
        sending = true
        error = null
        scope.launch {
            try {
                Net.api().appeal(AppealRequest(domain, reason.trim()))
                sent = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // HttpException, IOException, SerializationException, IllegalArgumentException → mesaj pe înțeles.
                Log.w(TAG, "Contestația nu a plecat: ${e.javaClass.simpleName}")
                error = NetErrors.userMessage(e)
            } finally {
                sending = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text(
            "Am blocat acest site: ${ShieldTexts.categoryLabel(category)}",
            style = MaterialTheme.typography.headlineMedium,
        )
        if (domain.isNotBlank()) Text(domain, style = MaterialTheme.typography.titleMedium)
        Text(
            "Scutul blochează pe telefonul tău site-urile de pariuri și pe cele pentru adulți. " + KidZoneTexts.block(zone),
            style = MaterialTheme.typography.bodyLarge,
        )
        when {
            sent -> Text(
                "Am trimis. Până se verifică, regula rămâne activă.",
                style = MaterialTheme.typography.titleMedium,
            )
            !canAppeal -> Text(
                "Pentru acest site nu pot trimite o contestație.",
                style = MaterialTheme.typography.bodyLarge,
            )
            else -> {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(APPEAL_REASON_MAX_LENGTH) },
                    label = { Text("De ce crezi asta? (opțional)") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !sending,
                    minLines = 2,
                )
                BigButton(
                    label = if (sending) "Se trimite…" else "Cred că e o greșeală",
                    onClick = sendAppeal,
                    enabled = !sending,
                )
                error?.let { ErrorCard(it) }
            }
        }
        BigOutlinedButton("Înapoi", onClick = { if (!nav.popBackStack()) nav.navigate(Routes.minorHome) })
    }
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
