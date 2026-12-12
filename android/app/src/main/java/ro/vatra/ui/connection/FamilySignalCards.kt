package ro.vatra.ui.connection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.SignalType
import ro.vatra.core.net.Net
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PersonHeader
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.formatLocalTime
import ro.vatra.ui.theme.openDialer
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraFamilySignals"
private const val HTTP_FORBIDDEN = 403
private const val FAMILY_POLL_MS = 15_000L

/** Tipurile coloanei „Țintă” din inbox: propunerile și rezumatele. */
val FAMILY_SIGNAL_KINDS: Set<SignalType> = setOf(SignalType.PROPOSAL, SignalType.ALL_GOOD)

/**
 * „Maria ar vrea să vorbiți”: „Sun-o acum” deschide formarea numărului salvat pe telefon (sau îl cere),
 * „Am vorbit” confirmă (`POST /signals/{id}/talked`) și înregistrează contactul. [onTalked] după reușită.
 */
@Composable
fun ProposalCard(item: InboxItem, onTalked: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askPhone by remember { mutableStateOf(false) }
    val person = PersonRef(id = item.subjectId, displayName = item.subjectName)
    val dial: (String) -> Unit = { phone -> error = if (openDialer(context, phone)) null else NO_DIALER_MESSAGE }

    InfoCard {
        PersonHeader(item.subjectName, item.subjectId, proposalHeadline(item.subjectName), formatLocalTime(item.createdAt))
        error?.let { MessageBox(it, MessageKind.ERROR) }
        BigButton(text = RomanianNames.callNow(item.subjectName), icon = R.drawable.ic_call_fill, onClick = {
            scope.launch {
                val phone = Session.phone(person.id)
                if (phone != null) dial(phone) else askPhone = true
            }
        })
        SecondaryButton(text = "Am vorbit", enabled = !busy, onClick = {
            val signalId = item.signalId ?: return@SecondaryButton
            scope.launch {
                busy = true
                when (val result = uiCall(TAG, "am vorbit") { Net.api().talked(signalId) }) {
                    is UiResult.Ok -> onTalked()
                    is UiResult.Error -> error = if (result.httpCode == HTTP_FORBIDDEN) {
                        "Nu mai ai acces la această propunere."
                    } else {
                        result.message
                    }
                }
                busy = false
            }
        })
    }
    if (askPhone) {
        PhoneDialog(
            personName = person.displayName,
            memberId = person.id,
            onDismiss = { askPhone = false },
            onSaved = { phone ->
                askPhone = false
                dial(phone)
            },
        )
    }
}

/** Rezumatul săptămânal: doar numere, fără butoane (nu cere nimic de la omul de sprijin). */
@Composable
fun AllGoodCard(item: InboxItem) {
    GroupedList {
        ListRow(
            title = allGoodText(item),
            detail = formatLocalTime(item.createdAt),
            leading = { Avatar(item.subjectName, item.subjectId) },
        )
    }
}

/** Cardurile PROPOSAL și ALL_GOOD dintr-o listă de inbox deja încărcată. */
@Composable
fun FamilySignalList(items: List<InboxItem>, onChanged: () -> Unit) {
    items.filter { it.kind == SignalType.PROPOSAL }.forEach { item ->
        key(item.signalId) { ProposalCard(item, onTalked = onChanged) }
    }
    items.filter { it.kind == SignalType.ALL_GOOD }.forEach { item ->
        key(item.signalId) { AllGoodCard(item) }
    }
}

/**
 * Pentru ecranele bunicii și ale minorului (care nu au inbox-ul omului de sprijin): propunerile și
 * rezumatele primite, din `GET /signals` (nu `/inbox`: acela ar marca drept văzute și cererile de
 * ajutor, care pe aceste ecrane nu apar), reîmprospătate cât ecranul e vizibil.
 */
@Composable
fun FamilySignalsSection() {
    var items by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    PollWhileVisible(key = refresh, intervalMs = FAMILY_POLL_MS) {
        when (val result = uiCall(TAG, "propunerile primite") { Net.api().familySignals() }) {
            is UiResult.Ok -> items = result.value.filter { it.kind in FAMILY_SIGNAL_KINDS }
            is UiResult.Error -> Unit  // ecranul principal nu se strică dacă nu e rețea
        }
    }
    FamilySignalList(items, onChanged = { refresh += 1 })
}
