package ro.vatra.ui.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.InviteItem
import ro.vatra.core.model.MeUpdate
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.Role
import ro.vatra.core.net.SessionGuard
import ro.vatra.core.net.accountCall
import ro.vatra.shield.onSessionLost
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Cât de des se reîmprospătează lista membrilor cât ecranul e deschis (ca să apară cine a intrat). */
private const val FAMILY_POLL_MS = 5_000L

/** Ce se poate face din „Familia mea”; fiecare câmp are o valoare goală, pentru capturi. */
class FamilyActions(
    val onHelpers: () -> Unit = {},
    val onKids: () -> Unit = {},
    val onInvited: () -> Unit = {},
    val onResendInvite: (InviteItem) -> Unit = {},
    val onCancelInvite: (InviteItem) -> Unit = {},
    val onMakeAdult: (MemberOut) -> Unit = {},
    val onRemove: (MemberOut) -> Unit = {},
    val me: MyProfileActions = MyProfileActions(),
)

/**
 * „Familia mea” (`GET /me/family`): membrii familiei, cu rolul lor. Un ADULT vede și invitațiile trimise (cu anulare
 * și retrimitere), poate invita pe cineva, poate da unui bunic rolul de adult și poate scoate un profil nefolosit.
 * Fiecare om (în afară de copil) își schimbă numele, trece între adult și bunic sau iese din familie. Cât e deschis,
 * lista se reîmprospătează, ca să se vadă imediat cine a intrat cu codul.
 */
@Composable
fun FamilyScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<MemberOut?>(null) }
    var family by remember { mutableStateOf<MyFamilyResponse?>(null) }
    var invites by remember { mutableStateOf<List<InviteItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = loadFamily()) {
            is UiResult.Ok -> {
                family = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
        me = Session.member()
        val current = family
        if (me?.role == Role.ADULT && current != null) {
            (loadInvites(current.family.id) as? UiResult.Ok)?.let { invites = it.value }
        }
    }
    PollWhileVisible(key = Unit, intervalMs = FAMILY_POLL_MS) { reload() }

    /** Rulează o schimbare; la reușită arată [done] (dacă are) și reîncarcă, la eroare arată mesajul serverului. */
    val change: (String?, suspend () -> UiResult<*>) -> Unit = { done, call ->
        scope.launch {
            when (val result = call()) {
                is UiResult.Ok -> {
                    notice = done
                    error = null
                    reload()
                }
                is UiResult.Error -> {
                    notice = null
                    error = result.message
                }
            }
        }
    }
    val familyId = family?.family?.id.orEmpty()
    val actions = FamilyActions(
        onHelpers = { nav.navigate(Routes.helpers) },
        onKids = { nav.navigate(Routes.kids) },
        onInvited = { scope.launch { reload() } },
        onResendInvite = { invite ->
            val sent = shareCode(context, invite.code)
            notice = if (sent) null else "Telefonul nu are o aplicație prin care să trimită codul."
        },
        onCancelInvite = { invite ->
            change("Invitația pentru ${invite.displayName} a fost anulată.") {
                accountCall("anularea invitației") { cancelInvite(familyId, invite.code) }
            }
        },
        onMakeAdult = { member ->
            change("${member.displayName} e acum adult.") {
                accountCall("rolul de adult") { makeAdult(familyId, member.id) }
            }
        },
        onRemove = { member ->
            change("${member.displayName} nu mai e în familie.") {
                accountCall("scoaterea din familie") { removeMember(familyId, member.id) }
            }
        },
        me = MyProfileActions(
            onRename = { name ->
                change("Am schimbat numele.") { renameMe(name) }
            },
            onBecomeElder = {
                scope.launch {
                    when (val result = accountCall("trecerea pe bunic") { updateMe(MeUpdate(role = Role.ELDER)) }) {
                        is UiResult.Ok -> {
                            Session.updateMember(result.value)
                            // Alt rol, alt ecran de start și alte file: se pornește de la capăt.
                            val start = Routes.startFor(result.value.role)
                            nav.navigate(start) { popUpTo(nav.graph.id) { inclusive = true } }
                        }
                        is UiResult.Error -> error = result.message
                    }
                }
            },
            onLeave = {
                scope.launch {
                    SessionGuard.whileLeaving<Unit> {
                        when (val result = accountCall("ieșirea din familie") { leaveFamily() }) {
                            is UiResult.Ok -> {
                                onSessionLost(context)
                                SessionGuard.clearNotice()
                            }
                            is UiResult.Error -> error = result.message
                        }
                    }
                }
            },
        ),
    )
    LaunchedEffect(Unit) { me = Session.member() }
    FamilyContent(
        family = family,
        me = me,
        error = error,
        onBack = tabBack(nav, Routes.family),
        onHelpers = actions.onHelpers,
        invites = invites,
        notice = notice,
        actions = actions,
    )
}

/** `PATCH /me` cu numele nou; la reușită, telefonul îl ține minte. */
private suspend fun renameMe(name: String): UiResult<MemberOut> {
    val result = accountCall("schimbarea numelui") { updateMe(MeUpdate(displayName = name)) }
    if (result is UiResult.Ok) Session.updateMember(result.value)
    return result
}

@Composable
fun FamilyContent(
    family: MyFamilyResponse?,
    me: MemberOut?,
    error: String?,
    onBack: (() -> Unit)?,
    onHelpers: () -> Unit,
    invites: List<InviteItem> = emptyList(),
    notice: String? = null,
    actions: FamilyActions = FamilyActions(),
) {
    var selected by remember { mutableStateOf<MemberOut?>(null) }
    var askAdult by remember { mutableStateOf<MemberOut?>(null) }
    var askRemove by remember { mutableStateOf<MemberOut?>(null) }
    val isAdult = me?.role == Role.ADULT

    VatraScreen(title = "Familia mea", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        notice?.let { MessageBox(it, MessageKind.SUCCESS) }
        if (family == null) {
            if (error == null) LoadingBlock()
        } else {
            SectionTitle(family.family.name)
            GroupedList {
                family.members.forEachIndexed { index, member ->
                    if (index > 0) RowDivider()
                    // Un adult poate umbla la alt om, dar nu la un copil: pe el îl administrează tutorele.
                    val manage = isAdult && member.id != me?.id && member.role != Role.MINOR
                    ListRow(
                        title = if (member.id == me?.id) "${member.displayName} (tu)" else member.displayName,
                        detail = roleLabel(member.role),
                        onClick = if (manage) ({ selected = member }) else null,
                        leading = { Avatar(member.displayName, member.id) },
                    )
                }
            }
            if (family.members.size <= 1) SectionNote("Deocamdată ești singur în familie. Invită-i pe cei dragi, fiecare pe telefonul lui.")
            if (isAdult) {
                InvitesList(invites, onResend = actions.onResendInvite, onCancel = actions.onCancelInvite)
                InviteSection(familyId = family.family.id, onInvited = actions.onInvited, onKids = actions.onKids)
            }
        }
        SectionTitle("Ajutor")
        GroupedList {
            MenuRow(
                "Oamenii mei de sprijin",
                R.drawable.ic_favorite,
                onHelpers,
                detail = "Cine e anunțat când ceri ajutor",
                tint = VatraColors.Danger,
            )
        }
        if (family != null && me != null && me.role != Role.MINOR) MyProfileSection(me, actions.me)
    }

    selected?.let { member ->
        MemberSheet(
            member = member,
            onDismiss = { selected = null },
            onMakeAdult = if (member.role == Role.ELDER) ({ selected = null; askAdult = member }) else null,
            onRemove = { selected = null; askRemove = member },
        )
    }
    askAdult?.let { member ->
        ConfirmDialog(
            title = "${member.displayName} primește rolul de adult?",
            text = "Ca adult, poate invita oameni în familie și poate fi tutorele unui copil. Nu mai primește " +
                "avertizările de bunic, dar poate trece oricând înapoi.",
            confirm = "Da, adult",
            onConfirm = { actions.onMakeAdult(member) },
            onDismiss = { askAdult = null },
        )
    }
    askRemove?.let { member ->
        ConfirmDialog(
            title = "Scoți profilul „${member.displayName}” din familie?",
            text = "Profilul și contul se șterg. Merge doar dacă n-a mai folosit Vatra de 7 zile; " +
                "altfel, omul iese singur, din „Familia mea”.",
            confirm = "Scoate din familie",
            destructive = true,
            onConfirm = { actions.onRemove(member) },
            onDismiss = { askRemove = null },
        )
    }
}
