package ro.vatra.ui.dns

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.core.model.DnsTokenCreated
import ro.vatra.core.model.DnsTokenStatus
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.HeroIcon
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraDns"

private const val INTRO_MINOR =
    "Scutul de pe telefon merge și pe laptop sau pe tabletă, prin browser. Pui în Chrome, Edge sau Firefox " +
        "o adresă doar a ta, iar browserul nu mai deschide site-urile de pariuri și pe cele pentru adulți, " +
        "după aceleași reguli ca telefonul. Vatra nu păstrează ce site-uri deschizi."
private const val INTRO_ADULT =
    "Poți bloca site-urile de pariuri și pe cele pentru adulți și pe laptopul tău, prin browser. Pui în " +
        "Chrome, Edge sau Firefox o adresă doar a ta, cu aceleași reguli ca scutul de pe telefoanele copiilor. " +
        "Vatra nu păstrează ce site-uri deschizi."
private const val HONEST_LIMIT =
    "Pe laptop, familia nu primește starea „protecția s-a oprit”: dacă adresa e scoasă din browser, " +
        "nu află nimeni. Scutul merge doar în browserul în care ai pus adresa."

/** Ce confirmare e deschisă: oprirea adresei sau o adresă nouă (amândouă o opresc pe cea de acum). */
private enum class Confirm { STOP, NEW }

/**
 * „Scutul și pe laptop”: adresa DoH a omului (`/shield/dns-token`), pentru DNS-ul securizat din browser.
 * Fiecare își face adresa doar pentru el. URL-ul se ține doar în memoria ecranului: la ieșire dispare,
 * iar serverul are doar HMAC-ul tokenului. Fără permisiuni noi.
 */
@Composable
fun FamilyDnsScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    var isMinor by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<DnsTokenStatus?>(null) }
    var created by remember { mutableStateOf<DnsTokenCreated?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    val run: (String, suspend () -> Unit) -> Unit = { what, block ->
        if (!busy) {
            busy = true
            error = null
            scope.launch {
                when (val result = uiCall(TAG, what) { block() }) {
                    is UiResult.Ok -> Unit
                    is UiResult.Error -> error = result.message
                }
                busy = false
            }
        }
    }
    val create: () -> Unit = {
        run("adresa DNS nouă") {
            val value = Net.api().createDnsToken()
            created = value
            status = DnsTokenStatus(active = true, createdAt = value.createdAt)
        }
    }
    val load: () -> Unit = { run("starea adresei DNS") { status = Net.api().dnsTokenStatus() } }
    val stop: () -> Unit = {
        run("oprirea adresei DNS") {
            status = Net.api().deleteDnsToken()
            created = null
        }
    }

    LaunchedEffect(Unit) {
        isMinor = Session.member()?.isMinor ?: true
        load()
    }

    FamilyDnsContent(
        isMinor = isMinor,
        status = status,
        created = created,
        busy = busy,
        error = error,
        onBack = { nav.popBackStack() },
        onRetry = load,
        onCreate = create,
        onNew = { confirm = Confirm.NEW },
        onStop = { confirm = Confirm.STOP },
    )

    when (confirm) {
        Confirm.STOP -> ConfirmDialog(
            title = "Oprești adresa?",
            text = "Browserele în care ai pus-o nu mai deschid niciun site până nu scoți adresa din setări " +
                "(DNS securizat).",
            confirm = "Oprește",
            onConfirm = stop,
            onDismiss = { confirm = null },
            destructive = true,
        )
        Confirm.NEW -> ConfirmDialog(
            title = "Faci o adresă nouă?",
            text = "Adresa de acum se oprește: browserele în care ai pus-o nu mai deschid site-uri " +
                "până nu pui în ele adresa nouă.",
            confirm = "Fă una nouă",
            onConfirm = create,
            onDismiss = { confirm = null },
        )
        null -> Unit
    }
}

@Composable
internal fun FamilyDnsContent(
    isMinor: Boolean,
    status: DnsTokenStatus?,
    created: DnsTokenCreated?,
    busy: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onCreate: () -> Unit,
    onNew: () -> Unit,
    onStop: () -> Unit,
) {
    VatraScreen(title = "Scutul și pe laptop", onBack = onBack) {
        HeroIcon(R.drawable.ic_computer)
        Text(if (isMinor) INTRO_MINOR else INTRO_ADULT, style = MaterialTheme.typography.bodyLarge)
        MessageBox(HONEST_LIMIT, MessageKind.INFO)
        error?.let { MessageBox(it, MessageKind.ERROR) }
        when {
            created != null -> {
                AddressCard(created.url)
                BrowserSteps()
                SmallLink("Oprește adresa", onClick = { if (!busy) onStop() })
            }
            status == null -> if (busy) LoadingBlock() else SecondaryButton(text = "Încearcă din nou", onClick = onRetry)
            status.active -> {
                val since = status.createdAt?.let { formatLocalTime(it) } ?: "ora necunoscută"
                GroupedList {
                    ListRow(
                        title = "Ai o adresă pornită",
                        detail = "Din: $since",
                        leading = { IconTile(R.drawable.ic_shield_check_fill, VatraColors.Safe) },
                    )
                }
                SectionNote("Se arată o singură dată. Dacă o vrei din nou, fă una nouă, iar cea veche se oprește.")
                BigButton(text = "Fă o adresă nouă", onClick = onNew, enabled = !busy)
                SmallLink("Oprește adresa", onClick = { if (!busy) onStop() })
            }
            else -> BigButton(text = if (busy) "Se face adresa…" else "Creează adresa", onClick = onCreate, enabled = !busy)
        }
    }
}
