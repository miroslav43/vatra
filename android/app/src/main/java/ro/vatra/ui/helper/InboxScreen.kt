package ro.vatra.ui.helper

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.sync.Mutex
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.core.Session
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.core.push.InboxEvents
import ro.vatra.ui.connection.ConnectionSuggestion
import ro.vatra.ui.connection.FAMILY_SIGNAL_KINDS
import ro.vatra.ui.connection.FamilySignalList
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.family.rememberPersonCaller
import ro.vatra.ui.kids.KidsAvailability
import ro.vatra.ui.kids.KidsHomeButton
import ro.vatra.ui.plans.PlansHomeCard
import ro.vatra.ui.settings.AccountReminderCard
import ro.vatra.ui.settings.rememberNeedsAccount
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.LocalVatraStyle
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraInbox"

/** Familia se schimbă rar: se recitește mult mai rar decât cererile. */
private const val FAMILY_POLL_MS = 30_000L

/**
 * Cererile pentru omul de sprijin (`GET /inbox`): la intrare, apoi la 3 s cât ecranul e vizibil și
 * imediat la o notificare (InboxEvents). Cererile de ajutor au doar situația, urgența și ora; starea
 * scutului are doar activ/oprit. Fără transcrieri, numere sau sume (nici nu există în contract).
 *
 * La adult e pagina de acasă; un minor care ajută pe cineva vede doar lista cererilor.
 */
@Composable
fun HelperInboxScreen(nav: NavController) {
    var items by remember { mutableStateOf<List<InboxItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val loading = remember { Mutex() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val reload: suspend () -> Unit = {
        if (loading.tryLock()) {
            try {
                when (val result = uiCall(TAG, "inbox") { Net.api().inbox() }) {
                    is UiResult.Ok -> {
                        items = result.value
                        error = null
                    }
                    is UiResult.Error -> error = result.message
                }
            } finally {
                loading.unlock()
            }
        }
    }

    PollWhileVisible(key = Unit) { reload() }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            InboxEvents.refresh.collect { reload() }
        }
    }

    val openRequest: (String) -> Unit = { incidentId -> nav.navigate(Routes.request(incidentId)) }
    if (LocalVatraStyle.current.role == Role.ADULT) {
        ParentHome(nav, items, error, openRequest)
    } else {
        RequestsContent(items, error, onOpen = openRequest, onBack = { nav.popBackStack() })
    }
}

@Composable
private fun ParentHome(nav: NavController, items: List<InboxItem>?, error: String?, onOpenRequest: (String) -> Unit) {
    var me by remember { mutableStateOf<MemberOut?>(null) }
    var family by remember { mutableStateOf<MyFamilyResponse?>(null) }
    var selected by remember { mutableStateOf<MemberOut?>(null) }
    var changePhone by remember { mutableStateOf<PersonRef?>(null) }

    LaunchedEffect(Unit) { me = Session.member() }
    PollWhileVisible(key = Unit, intervalMs = FAMILY_POLL_MS) {
        // Fără rețea, eroarea o arată deja cererile; familia rămâne cea de dinainte.
        (loadFamily() as? UiResult.Ok)?.let { family = it.value }
    }
    val kidsAvailable by KidsAvailability.available.collectAsStateWithLifecycle()
    val needsAccount = rememberNeedsAccount()

    val caller = rememberPersonCaller()
    ParentHomeContent(
        state = ParentHomeState(me?.id, me?.displayName, items, family, error),
        actions = ParentHomeActions(
            onOpenRequest = onOpenRequest,
            onPerson = { selected = it },
            onCall = caller::call,
            onInvite = { nav.navigate(Routes.family) },
            onCheckMessage = { nav.navigate(Routes.check) },
            onProposePlan = { nav.navigate(Routes.proposePlan) },
        ),
        notices = {
            // Cine a intrat înainte de conturi nu e dat afară: primește cardul până își face cont.
            if (needsAccount) AccountReminderCard(onOpen = { nav.navigate(Routes.account) })
            // „Maria ar vrea să vorbiți” și rezumatele săptămânale: sub cereri, fiindcă nu sunt urgente.
            FamilySignalList(
                items.orEmpty().filter { it.kind in FAMILY_SIGNAL_KINDS },
                onChanged = { InboxEvents.requestRefresh() },
            )
            ConnectionSuggestion()  // agentul Legătură: doar pentru omul de pe acest telefon
            KidsHomeButton(nav)     // apare doar când un copil așteaptă un răspuns
            PlansHomeCard(nav)
        },
    )

    val current = family
    selected?.let { member ->
        val person = PersonRef(member.id, member.displayName)
        PersonSheet(
            member = member,
            detail = if (current != null) memberDetail(member, current, items.orEmpty()) else "",
            onDismiss = { selected = null },
            // Un copil fără telefon nu are cum să fie sunat.
            onCall = if (member.hasPhone) ({ selected = null; caller.call(person) }) else null,
            onChangePhone = { selected = null; changePhone = person },
            onProposePlan = { selected = null; nav.navigate(Routes.proposePlan) },
            onKidZone = if (kidsAvailable == true) ({ selected = null; nav.navigate(Routes.kids) }) else null,
        )
    }
    changePhone?.let { person ->
        PhoneDialog(person.displayName, person.id, onDismiss = { changePhone = null }, onSaved = { changePhone = null })
    }
}

/** Doar cererile, pentru un minor care ajută pe cineva (în demo, Andrei pe bunica). */
@Composable
fun RequestsContent(items: List<InboxItem>?, error: String?, onOpen: (String) -> Unit, onBack: () -> Unit) {
    VatraScreen(title = "Cereri de ajutor", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (items == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        val open = items.filter { it.isOpenRequest }
        val closed = items.filter { it.isRequest && !it.isOpenRequest }
        if (open.isEmpty()) {
            EmptyState(R.drawable.ic_check_circle, "Nicio cerere deschisă", "Te anunțăm când cineva are nevoie de tine.")
        }
        open.forEach { item -> HelpRequestCard(item, onOpen) }
        FamilySignalList(items.filter { it.kind in FAMILY_SIGNAL_KINDS }, onChanged = { InboxEvents.requestRefresh() })
        if (closed.isNotEmpty()) {
            SectionTitle("Încheiate")
            GroupedList {
                closed.forEachIndexed { index, item ->
                    if (index > 0) RowDivider()
                    ClosedRequestRow(item, onOpen)
                }
            }
        }
    }
}
