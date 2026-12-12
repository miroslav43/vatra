package ro.vatra.ui.helper

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.HearthCard
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Culorile pătratelor din „Ce poți face”, ca în Setări pe iPhone (doar decorative). */
internal val TILE_GREEN = Color(0xFF34C759)
internal val TILE_ORANGE = Color(0xFFFF9500)

/** Ce știe ecranul de acasă al părintelui. null = încă se încarcă. */
data class ParentHomeState(
    val myId: String? = null,
    val myName: String? = null,
    val inbox: List<InboxItem>? = null,
    val family: MyFamilyResponse? = null,
    val error: String? = null,
)

class ParentHomeActions(
    val onOpenRequest: (String) -> Unit,
    val onPerson: (MemberOut) -> Unit,
    val onCall: (PersonRef) -> Unit,
    val onInvite: () -> Unit,
    val onCheckMessage: () -> Unit,
    val onProposePlan: () -> Unit,
)

/**
 * Acasă la părinte (runda 3, ca Sănătate): focul cu propoziția de stare, cererile deschise, apoi familia (cu apel
 * direct) și ce poate face. La adulți nu apare nicio stare (principiul 5); la minori, doar dacă scutul e pornit (principiul 6).
 *
 * @param notices cardurile care își încarcă singure datele (propuneri, sugestii, copii, planuri).
 */
@Composable
fun ParentHomeContent(state: ParentHomeState, actions: ParentHomeActions, notices: @Composable () -> Unit = {}) {
    VatraScreen(title = "Acasă") {
        state.error?.let { MessageBox(it, MessageKind.ERROR) }
        when {
            state.inbox != null -> {
                val status = homeStatus(state.inbox)
                HearthCard(status.hearth, status.sentence, detail = status.detail)
                state.inbox.filter { it.isOpenRequest }.forEach { item -> HelpRequestCard(item, actions.onOpenRequest) }
            }
            state.error == null -> LoadingBlock()
        }
        notices()
        SectionTitle("Familia")
        FamilyGroup(state, actions)
        SectionTitle("Ce poți face")
        GroupedList {
            MenuRow("Verifică un mesaj", R.drawable.ic_chat, actions.onCheckMessage, detail = "Un SMS, un e-mail sau o captură", tint = TILE_GREEN)
            RowDivider()
            MenuRow("Propune un plan", R.drawable.ic_event, actions.onProposePlan, detail = "O înțelegere mică cu cineva drag", tint = TILE_ORANGE)
        }
    }
}

@Composable
private fun FamilyGroup(state: ParentHomeState, actions: ParentHomeActions) {
    val family = state.family
    GroupedList {
        family?.members?.filter { it.id != state.myId }?.forEach { member ->
            // Un copil fără telefon nu apare la „Sună”.
            val person = PersonRef(member.id, member.displayName)
            val callButton: (@Composable () -> Unit)? =
                if (member.hasPhone) ({ CallButton(member) { actions.onCall(person) } }) else null
            ListRow(
                title = member.displayName,
                detail = memberDetail(member, family, state.inbox.orEmpty()),
                onClick = { actions.onPerson(member) },
                leading = { Avatar(member.displayName, member.id) },
                trailing = callButton,
            )
            RowDivider()
        }
        ListRow(
            title = "Invită pe cineva",
            onClick = actions.onInvite,
            leading = { IconTile(R.drawable.ic_person_add) },
        )
    }
}

/** Un singur fapt despre fiecare: scutul, la minori; la ceilalți, doar legătura dintre noi. */
internal fun memberDetail(member: MemberOut, family: MyFamilyResponse, inbox: List<InboxItem>): String = when {
    member.role == Role.MINOR -> when (shieldActive(member.id, inbox)) {
        true -> "Scutul e pornit"
        false -> "Scutul e oprit"
        null -> "Copil"
    }
    family.supported.any { it.id == member.id } -> "Te poate chema în ajutor"
    family.helpers.any { it.id == member.id } -> "Te ajută la nevoie"
    else -> "Adult"
}

@Composable
private fun CallButton(member: MemberOut, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = SemanticsRole.Button, onClickLabel = "Sună", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_call_fill),
                contentDescription = "Sună pe ${member.displayName}",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
