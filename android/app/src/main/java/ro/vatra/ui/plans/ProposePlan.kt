package ro.vatra.ui.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.PlanKind
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.family.roleLabel
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraScreen

/**
 * „Propune un plan”: omul din familie (`GET /me/family`), apoi tipul de plan din catalog, apoi
 * „Trimite propunerea”. Celălalt vede propunerea abia când deschide aplicația (fără notificare).
 * [onSent] primește mesajul de confirmare pentru lista de planuri.
 */
@Composable
fun ProposePlanView(onSent: (String) -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<MemberOut?>(null) }
    var members by remember { mutableStateOf<List<MemberOut>?>(null) }
    var partner by remember { mutableStateOf<MemberOut?>(null) }
    var kind by remember { mutableStateOf<PlanKind?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        me = Session.member()
        when (val result = loadFamily()) {
            is UiResult.Ok -> members = result.value.members
            is UiResult.Error -> error = result.message
        }
    }

    val send: () -> Unit = send@{
        val chosenPartner = partner ?: return@send
        val chosenKind = kind ?: return@send
        sending = true
        error = null
        scope.launch {
            when (val result = proposePlan(chosenPartner.id, chosenKind)) {
                is UiResult.Ok -> onSent("Am trimis propunerea. ${chosenPartner.displayName} o vede când deschide aplicația.")
                is UiResult.Error -> error = result.message
            }
            sending = false
        }
    }

    VatraScreen(title = "Propune un plan", onBack = onCancel) {
        val all = members
        if (all == null) {
            if (error == null) LoadingBlock()
        } else {
            PartnerChoice(
                candidates = all.filter { it.id != me?.id },
                selected = partner,
                onSelect = { chosen ->
                    partner = chosen
                    if (kind != null && kind !in allowedKinds(me, chosen)) kind = null
                },
            )
        }
        partner?.let { chosen ->
            KindChoice(kinds = allowedKinds(me, chosen), partnerName = chosen.displayName, selected = kind, onSelect = { kind = it })
        }
        val chosen = partner
        if (chosen != null && kind != null) {
            Text(
                "${chosen.displayName} vede propunerea când deschide aplicația. Planul îl vedeți doar voi doi.",
                style = MaterialTheme.typography.bodyMedium,
            )
            BigButton(text = if (sending) "Se trimite…" else "Trimite propunerea", enabled = !sending, onClick = send)
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        SmallLink("Renunț", onClick = onCancel)
    }
}

@Composable
private fun PartnerChoice(candidates: List<MemberOut>, selected: MemberOut?, onSelect: (MemberOut) -> Unit) {
    Text("Cu cine?", style = MaterialTheme.typography.titleLarge)
    if (candidates.isEmpty()) {
        Text(
            "Deocamdată ești singur în familie. Invită pe cineva din „Familia mea”, apoi propune-i un plan.",
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { member ->
            ChoiceRow(
                selected = selected?.id == member.id,
                title = member.displayName,
                detail = roleLabel(member.role),
                onClick = { onSelect(member) },
            )
        }
    }
}

@Composable
private fun KindChoice(kinds: List<PlanKind>, partnerName: String, selected: PlanKind?, onSelect: (PlanKind) -> Unit) {
    Text("Ce plan?", style = MaterialTheme.typography.titleLarge)
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        kinds.forEach { option ->
            ChoiceRow(
                selected = selected == option,
                title = PlanTexts.title(option),
                detail = PlanTexts.sentence(option, partnerName),
                onClick = { onSelect(option) },
            )
        }
    }
}

/** Un rând de ales (radio), mare și ușor de atins; tot rândul se apasă. */
@Composable
internal fun ChoiceRow(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    Surface(
        color = if (selected) VatraColors.CalmContainer else VatraColors.PaperMuted,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
    ) {
        Row(
            modifier = Modifier.padding(VatraDimens.Gap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(selected = selected, onClick = null)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
