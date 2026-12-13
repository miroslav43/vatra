package ro.vatra.tv

import android.app.Activity
import android.content.ActivityNotFoundException
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.QrCode
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import ro.vatra.core.KidNotice
import ro.vatra.core.model.KidPolicy
import ro.vatra.shield.ShieldController

/*
 * Înainte de prima oră de desene: codul de conectare, salutul cu informarea și închiderea YouTube-ului obișnuit.
 */

@Composable
fun LoadingScreen(problem: String?) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(problem ?: "Se încarcă…", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/** Codul mare, sau formularul cu contul copilului: a doua cale, la alegere. */
@Composable
fun PairScreen(vm: TvViewModel) {
    if (vm.login.open) LoginScreen(vm.login) else CodeScreen(vm)
}

/** Codul mare și ce are de făcut părintele cu el. Întreabă serverul doar cât ecranul se vede. */
@Composable
private fun CodeScreen(vm: TvViewModel) {
    val account = remember { FocusRequester() }
    FocusOnStart(account)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (vm.phase == TvPhase.PAIRING) delay(vm.pairStep())
        }
    }
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvDimens.Gap)) {
            Text("Conectează televizorul la Vatra", style = MaterialTheme.typography.headlineLarge)
            if (vm.wasDisconnected) TvNote("Televizorul a fost deconectat. Îl poți conecta din nou cu un cod.")
            Text("Pentru părinte, în 3 pași:", style = MaterialTheme.typography.bodyLarge, color = TvColors.TextSoft)
            Text("1.  Deschide Vatra pe telefon", style = MaterialTheme.typography.headlineSmall)
            Text("2.  Copiii mei → copilul tău → Televizor și browser", style = MaterialTheme.typography.headlineSmall)
            Text("3.  Apasă „Scanează codul QR” și îndreaptă telefonul spre ecran", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Merge și să scrii codul de sub QR. Dacă nu ai încă un copil în listă, adaugă-l întâi din „Copiii mei”. " +
                    "Televizorul se conectează singur. Un cod ține 10 minute, apoi apare altul.",
                style = MaterialTheme.typography.bodyMedium,
                color = TvColors.TextSoft,
            )
            TvNote(vm.pairing.problem)
            Text(
                "Copilul are deja un nume de utilizator și o parolă de la părinte? Poate intra și singur.",
                style = MaterialTheme.typography.bodyMedium,
                color = TvColors.TextSoft,
            )
            TvButton("Intră cu contul copilului", vm.login::show, Modifier.focusRequester(account))
        }
        Box(
            modifier = Modifier
                .width(390.dp)
                .background(TvColors.Card, RoundedCornerShape(20.dp))
                .padding(vertical = 48.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val code = vm.pairing.code
            if (code == null) {
                CircularProgressIndicator()
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    QrCode(code, size = 240.dp, description = "Codul QR de conectare")
                    // Literele cu aceeași lățime încap mereu și nu se confundă între ele.
                    Text(
                        code,
                        fontSize = 56.sp,
                        lineHeight = 64.sp,
                        letterSpacing = 6.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Salutul și informarea. [onClose] e null până se citește, și din nou când crește treapta: se apasă „Am înțeles”. */
@Composable
fun NoticeScreen(vm: TvViewModel, policy: KidPolicy, onClose: (() -> Unit)? = null) {
    if (onClose == null && KidNotice.isOutdated(policy.noticeVersion)) return OutdatedScreen()
    TvReadScreen(
        title = if (onClose == null) "Salut, ${policy.displayName}! Uite cum funcționează Vatra" else "Cum funcționează Vatra",
        buttons = { first ->
            if (onClose == null) {
                TvButton("Am înțeles", vm::confirmNotice, first, primary = true)
            } else {
                TvButton("Înapoi", onClose, first)
            }
        },
    ) {
        TvNote(vm.note)
        Text(TvTexts.howItWorks(policy.tier), style = MaterialTheme.typography.bodyLarge)
        Text("Cu săgeata în jos citești tot.", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextSoft)
        KidNotice.sections(policy.tier).forEach { section ->
            Text(section.title, style = MaterialTheme.typography.headlineSmall)
            section.lines.forEach { TvBullet(it) }
        }
    }
}

/** Serverul cere o informare mai nouă decât textul din aplicație: aici nu e nimic de confirmat. */
@Composable
private fun OutdatedScreen() {
    TvReadScreen(title = KidNotice.UPDATE_FIRST, buttons = {}) {
        Text(
            "S-a schimbat textul despre ce se vede, iar aplicația de pe televizor e veche și nu îl are. Roagă un om mare " +
                "să o actualizeze.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Până atunci, de pe televizorul acesta nu se trimite nimic despre tine.",
            style = MaterialTheme.typography.bodyLarge,
            color = TvColors.TextSoft,
        )
    }
}

private const val WHY_SHIELD =
    "Vatra poate închide YouTube-ul obișnuit pe acest televizor, ca lista voastră și limita de minute să conteze. " +
        "Video-urile aprobate merg mai departe aici, în Vatra. În „Pauză pentru adulți” totul se deschide la loc."

private const val WHY_VPN =
    "Televizorul va întreba de o conexiune VPN: apasă OK. E un VPN local, doar pe televizor: verifică numele " +
        "site-urilor cerute, nu vede ce faci pe ele. Închide și site-urile de pariuri și pentru adulți."

/** Pasul pentru părinte, o singură dată, înaintea informării copilului. Se poate face și mai târziu, din „Setări”. */
@Composable
fun ShieldScreen(shield: TvShieldStep) {
    BackHandler(onBack = shield::notNow)      // Înapoi nu e o scurtătură: cere PIN-ul ca „Nu acum”
    val (start, problem) = rememberShieldStart(onDone = shield::close)
    TvReadScreen(
        title = "Pentru părinte: închidem YouTube-ul obișnuit?",
        buttons = { first ->
            TvButton("Închide-l", start, first, primary = true)
            TvButton("Nu acum", shield::notNow)
        },
    ) {
        Text(WHY_SHIELD, style = MaterialTheme.typography.bodyLarge)
        Text(WHY_VPN, style = MaterialTheme.typography.bodyLarge)
        Text(
            "Întrebarea e pentru părinte, înainte să citească copilul. Dacă ai pus un PIN în Vatra, „Nu acum” îl cere.",
            style = MaterialTheme.typography.bodyMedium,
            color = TvColors.TextSoft,
        )
        TvNote(problem)
    }
}

/** „Nu acum” cere PIN-ul părintelui: un copil nu poate lăsa singur YouTube-ul obișnuit deschis. */
@Composable
fun ShieldPinScreen(shield: TvShieldStep) {
    BackHandler(onBack = shield::cancelPin)
    PinScreen(
        title = "Scrie PIN-ul părintelui",
        text = "Doar un părinte poate lăsa YouTube-ul obișnuit deschis. Se poate schimba oricând din „Setări”.",
        note = shield.note,
        busy = shield.busy,
        onSubmit = shield::skip,
    )
}

@Composable
fun SettingsScreen(vm: TvViewModel) {
    val running by ShieldController.running.collectAsStateWithLifecycle()
    val lastError by ShieldController.lastError.collectAsStateWithLifecycle()
    val (start, problem) = rememberShieldStart(onDone = {})
    TvReadScreen(
        title = "Setări",
        buttons = { first ->
            TvButton("Înapoi", vm::back, first)
            if (!running) TvButton("Închide YouTube-ul obișnuit", start)
            TvButton("Cum funcționează Vatra", { vm.open(TvPage.Notice) })
        },
    ) {
        Text(
            if (running) "YouTube-ul obișnuit este închis pe acest televizor." else "YouTube-ul obișnuit este deschis pe acest televizor.",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(WHY_SHIELD, style = MaterialTheme.typography.bodyLarge)
        if (!running) Text(WHY_VPN, style = MaterialTheme.typography.bodyLarge)
        TvNote(problem ?: lastError.takeIf { !running })
        Text(
            "Lista, limita de minute și deconectarea televizorului se pot schimba oricând din Vatra, pe telefonul părintelui.",
            style = MaterialTheme.typography.bodyMedium,
            color = TvColors.TextSoft,
        )
    }
}

/** Cererea de acord VPN a sistemului, apoi pornirea scutului. Al doilea: ce nu a mers. */
@Composable
private fun rememberShieldStart(onDone: () -> Unit): Pair<() -> Unit, String?> {
    val context = LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            ShieldController.start(context)
            onDone()
        } else {
            problem = "Fără acord, YouTube-ul obișnuit rămâne deschis. Poți încerca oricând din nou."
        }
    }
    val start: () -> Unit = {
        problem = null
        val consent = ShieldController.prepareIntent(context)
        if (consent == null) {
            ShieldController.start(context)
            onDone()
        } else {
            try {
                launcher.launch(consent)
            } catch (e: ActivityNotFoundException) {
                Log.w(TvViewModel.TAG, "Televizorul nu are dialogul de acord VPN")
                problem = "Televizorul acesta nu permite închiderea YouTube-ului din Vatra."
            }
        }
    }
    return start to problem
}
