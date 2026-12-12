package ro.vatra.ui.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.Avatar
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

/**
 * „Familia mea” (`GET /me/family`): membrii familiei, cu rolul lor. Un ADULT are și „Invită pe cineva”.
 * Legătura spre „Oamenii mei de sprijin”. Cât e deschis, lista se reîmprospătează, ca să se vadă
 * imediat cine a intrat cu codul.
 */
@Composable
fun FamilyScreen(nav: NavController) {
    var me by remember { mutableStateOf<MemberOut?>(null) }
    var family by remember { mutableStateOf<MyFamilyResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { me = Session.member() }
    PollWhileVisible(key = Unit, intervalMs = FAMILY_POLL_MS) {
        when (val result = loadFamily()) {
            is UiResult.Ok -> {
                family = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    FamilyContent(
        family = family,
        me = me,
        error = error,
        onBack = tabBack(nav, Routes.family),
        onHelpers = { nav.navigate(Routes.helpers) },
    )
}

@Composable
fun FamilyContent(family: MyFamilyResponse?, me: MemberOut?, error: String?, onBack: (() -> Unit)?, onHelpers: () -> Unit) {
    VatraScreen(title = "Familia mea", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (family == null) {
            if (error == null) LoadingBlock()
        } else {
            SectionTitle(family.family.name)
            GroupedList {
                family.members.forEachIndexed { index, member ->
                    if (index > 0) RowDivider()
                    ListRow(
                        title = if (member.id == me?.id) "${member.displayName} (tu)" else member.displayName,
                        detail = roleLabel(member.role),
                        leading = { Avatar(member.displayName, member.id) },
                    )
                }
            }
            if (family.members.size <= 1) SectionNote("Deocamdată ești singur în familie. Invită-i pe cei dragi, fiecare pe telefonul lui.")
            if (me?.role == Role.ADULT) InviteSection(familyId = family.family.id)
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
    }
}
