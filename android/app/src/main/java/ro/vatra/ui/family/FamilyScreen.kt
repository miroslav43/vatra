package ro.vatra.ui.family

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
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

    VatraScreen(title = "Familia mea", onBack = tabBack(nav, Routes.family)) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        val current = family
        if (current == null) {
            if (error == null) LoadingBlock()
        } else {
            FamilyMembers(current, myId = me?.id)
            if (me?.role == Role.ADULT) InviteSection(familyId = current.family.id)
        }
        SmallLink("Oamenii mei de sprijin", onClick = { nav.navigate(Routes.helpers) })
    }
}

@Composable
private fun FamilyMembers(family: MyFamilyResponse, myId: String?) {
    Text(family.family.name, style = MaterialTheme.typography.titleLarge)
    if (family.members.size <= 1) {
        Text(
            "Deocamdată ești singur în familie. Invită-i pe cei dragi, fiecare pe telefonul lui.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    family.members.forEach { member ->
        InfoCard {
            val suffix = if (member.id == myId) " (tu)" else ""
            Text(member.displayName + suffix, style = MaterialTheme.typography.titleMedium)
            Text(roleLabel(member.role), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
