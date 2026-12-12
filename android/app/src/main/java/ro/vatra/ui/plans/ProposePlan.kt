package ro.vatra.ui.plans

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.PlanKind
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.family.roleLabel
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Choice
import ro.vatra.ui.theme.ChoiceGroup
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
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
                // Un copil fără telefon nu poate face planuri cu nimeni.
                candidates = all.filter { it.id != me?.id && it.hasPhone },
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
            SectionNote("${chosen.displayName} vede propunerea când deschide aplicația. Planul îl vedeți doar voi doi.")
            BigButton(text = if (sending) "Se trimite…" else "Trimite propunerea", enabled = !sending, onClick = send)
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        SmallLink("Renunț", onClick = onCancel)
    }
}

@Composable
internal fun PartnerChoice(candidates: List<MemberOut>, selected: MemberOut?, onSelect: (MemberOut) -> Unit) {
    if (candidates.isEmpty()) {
        EmptyState(
            R.drawable.ic_group,
            "Deocamdată ești singur în familie",
            "Invită pe cineva din „Familia mea”, apoi propune-i un plan.",
        )
        return
    }
    SectionTitle("Cu cine?")
    ChoiceGroup(
        choices = candidates.map { Choice(it.id, it.displayName, roleLabel(it.role)) },
        selected = selected?.id,
        onSelect = { id -> onSelect(candidates.first { it.id == id }) },
        leading = { id -> Avatar(candidates.first { it.id == id }.displayName, id) },
    )
}

@Composable
internal fun KindChoice(kinds: List<PlanKind>, partnerName: String, selected: PlanKind?, onSelect: (PlanKind) -> Unit) {
    SectionTitle("Ce plan?")
    ChoiceGroup(
        choices = kinds.map { Choice(it, PlanTexts.title(it), PlanTexts.sentence(it, partnerName)) },
        selected = selected,
        onSelect = onSelect,
    )
}
