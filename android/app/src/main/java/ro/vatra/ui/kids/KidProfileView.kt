package ro.vatra.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.R
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.ChannelSuggestion
import ro.vatra.core.model.CompareKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidProfilesOut
import ro.vatra.core.model.ParentProfile
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.Choice
import ro.vatra.ui.theme.ChoiceGroup
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

enum class ProfilePart { PARENT, AI, COMPARE }

/** Ce se poate face din „Profilul lui …”. */
class KidProfileActions(
    val onPart: (ProfilePart) -> Unit,
    val onEdit: () -> Unit,
    val onApprove: (ChannelSuggestion) -> Unit,
    val onBuild: () -> Unit,
    /** Sub cifre, „Vezi căutările pe teme grele”: istoricul filtrat. null = fără link. */
    val onHeavySearches: (() -> Unit)? = null,
)

/** Cele două profiluri ale copilului, cel scris de părinte și cel făcut de AI, și unde diferă. */
@Composable
fun KidProfileView(kid: KidOut, onBack: () -> Unit, onHeavySearches: (() -> Unit)? = null) {
    var profiles by remember { mutableStateOf<KidProfilesOut?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf(emptySet<String>()) }
    var part by rememberSaveable { mutableStateOf(ProfilePart.PARENT) }
    var draft by rememberSaveable(stateSaver = ParentDraftSaver) { mutableStateOf<ParentProfile?>(null) }
    var justSaved by remember { mutableStateOf(false) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("profilurile") { profiles(kid.id) }) {
            is UiResult.Ok -> {
                profiles = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LaunchedEffect(kid.id) { reload() }
    val actions = rememberKidActions(reload)

    val editing = draft
    if (editing != null) {
        ParentProfileEditor(
            kidId = kid.id,
            saved = profiles?.parent?.profile,
            draft = editing,
            onDraft = { draft = it },
            onSaved = { result ->
                profiles = result
                error = null
                justSaved = true
                part = ProfilePart.PARENT
                draft = null
            },
            onLeave = { draft = null },
        )
        return
    }

    KidProfileViewContent(
        kidName = kid.displayName,
        profiles = profiles,
        part = part,
        error = error,
        saved = justSaved,
        approved = approved,
        state = actions,
        onBack = onBack,
        actions = KidProfileActions(
            onPart = {
                part = it
                justSaved = false
            },
            onEdit = {
                justSaved = false
                draft = profiles?.parent?.profile ?: ParentProfile()
            },
            onApprove = { suggestion ->
                val item = suggestion.item
                actions.run("Am aprobat canalul „${item.title}”.", {
                    kidCall("canalul propus") { approve(kid.id, ApprovalCreate(item.kind, item.target, topic = suggestion.topic)) }
                }) { approved = approved + item.target }
            },
            onBuild = {
                actions.run("Profilul e gata.", { kidCall("profilul nou") { buildProfile(kid.id) } }) { built ->
                    profiles = profiles?.copy(ai = built)
                }
            },
            onHeavySearches = onHeavySearches,
        ),
    )
}

@Composable
fun KidProfileViewContent(
    kidName: String,
    profiles: KidProfilesOut?,
    part: ProfilePart,
    error: String?,
    saved: Boolean,
    approved: Set<String>,
    state: KidActions,
    onBack: () -> Unit,
    actions: KidProfileActions,
) {
    VatraScreen(title = "Profilul ${RomanianNames.genitive(kidName)}", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (saved) MessageBox("Am salvat profilul.", MessageKind.SUCCESS)
        ActionMessages(state)
        if (profiles == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        ChoiceGroup(choices = partChoices(profiles), selected = part, onSelect = actions.onPart)
        when (part) {
            ProfilePart.PARENT -> ParentProfilePart(profiles.parent, actions.onEdit)
            ProfilePart.AI -> AiProfilePart(
                kidName, profiles.ai, approved, state.busy, actions.onApprove, actions.onBuild, actions.onHeavySearches,
            )
            ProfilePart.COMPARE -> ComparePart(profiles, state.busy, actions.onEdit, actions.onBuild)
        }
    }
}

/** Selectorul spune și ce lipsește, fără să fie nevoie să deschizi fiecare parte. */
private fun partChoices(profiles: KidProfilesOut): List<Choice<ProfilePart>> {
    val differences = profiles.compare.count { it.kind == CompareKind.DIFFERS }
    val compared = when {
        profiles.parent == null || profiles.ai == null -> "E nevoie de amândouă profilurile"
        profiles.compare.isEmpty() -> "Încă nu sunt comparate"
        differences == 0 -> "Nicio diferență"
        else -> KidTexts.differences(differences).replaceFirstChar(Char::uppercase)
    }
    return listOf(
        Choice(ProfilePart.PARENT, "Ce știi tu", if (profiles.parent == null) "Încă nescris" else "Profilul scris de părinte"),
        Choice(ProfilePart.AI, "Ce vede Vatra", profiles.ai?.let(::weekText) ?: "Încă nefăcut"),
        Choice(ProfilePart.COMPARE, "Unde diferă", compared),
    )
}

/** „Unde diferă”: întâi ce nu se potrivește, apoi ce e nou, la urmă ce spun amândouă. */
@Composable
private fun ComparePart(profiles: KidProfilesOut, busy: Boolean, onEdit: () -> Unit, onBuild: () -> Unit) {
    val buildButton: @Composable () -> Unit = {
        BigButton(if (busy) "Așteaptă puțin…" else "Fă-l acum", enabled = !busy, onClick = onBuild)
    }
    val writeButton: @Composable () -> Unit = { BigButton("Scrie profilul", onClick = onEdit) }
    when {
        profiles.parent == null && profiles.ai == null -> EmptyState(
            R.drawable.ic_visibility,
            "Lipsesc amândouă profilurile",
            "Scrie întâi ce știi tu. Profilul făcut de Vatra vine singur, după ce copilul se uită la ceva.",
            writeButton,
        )
        profiles.parent == null -> EmptyState(
            R.drawable.ic_face,
            "Lipsește profilul scris de tine",
            "Scrie-l, iar Vatra îl compară cu ce vede ea.",
            writeButton,
        )
        profiles.ai == null -> EmptyState(
            R.drawable.ic_visibility,
            "Lipsește profilul făcut de Vatra",
            "${KidAgentTexts.WHEN_MADE} Îl poți cere și acum; poate dura un minut.",
            buildButton,
        )
        profiles.compare.isEmpty() -> EmptyState(
            R.drawable.ic_info,
            "Încă nu sunt comparate",
            "Vatra le compară când salvezi „Ce știi tu” sau când face un profil nou.",
        )
        else -> listOf(
            CompareKind.DIFFERS to "Diferă",
            CompareKind.NEW to "Nou, nu ai scris despre asta",
            CompareKind.AGREES to "Se potrivesc",
        ).forEach { (kind, title) ->
            val notes = profiles.compare.filter { it.kind == kind }
            if (notes.isNotEmpty()) {
                SectionTitle(title)
                InfoCard { Bullets(notes.map { it.text }) }
            }
        }
    }
}
