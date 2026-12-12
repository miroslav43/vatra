package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.ChannelSuggestion
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidProfileOut
import ro.vatra.core.model.ProfileNote
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraScreen

private const val NOT_FOUND = 404
private const val SOURCE_RULES = "RULES"

/** Profilul săptămânii, cum îl vede tutorele, cu canalele propuse și răspunsul copilului. */
@Composable
fun KidProfileView(kid: KidOut, onBack: () -> Unit) {
    var profile by remember { mutableStateOf<KidProfileOut?>(null) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf(emptySet<String>()) }
    val actions = rememberKidActions()

    LaunchedEffect(kid.id) {
        when (val result = kidCall("profilul") { profile(kid.id) }) {
            is UiResult.Ok -> profile = result.value
            is UiResult.Error -> if (result.httpCode == NOT_FOUND) missing = true else error = result.message
        }
    }

    KidProfileViewContent(
        kidName = kid.displayName,
        current = profile,
        missing = missing,
        error = error,
        approved = approved,
        actions = actions,
        onBack = onBack,
        onApprove = { suggestion ->
            val item = suggestion.item
            actions.run("Am aprobat canalul „${item.title}”.", {
                kidCall("canalul propus") { approve(kid.id, ApprovalCreate(item.kind, item.target, topic = suggestion.topic)) }
            }) { approved = approved + item.target }
        },
        onBuild = {
            actions.run(null, { kidCall("profilul nou") { buildProfile(kid.id) } }) {
                profile = it
                missing = false
            }
        },
    )
}

@Composable
fun KidProfileViewContent(
    kidName: String,
    current: KidProfileOut?,
    missing: Boolean,
    error: String?,
    approved: Set<String>,
    actions: KidActions,
    onBack: () -> Unit,
    onApprove: (ChannelSuggestion) -> Unit,
    onBuild: () -> Unit,
) {
    VatraScreen(title = "Profilul săptămânii", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        if (current == null && !missing) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (current == null) {
            EmptyState(
                R.drawable.ic_visibility,
                "Încă nu e un profil",
                "Se face o dată pe săptămână, din ce a văzut $kidName.",
            )
        } else {
            ProfileContent(current)
            current.kidReply?.let { reply ->
                InfoCard(color = VatraColors.CalmContainer) {
                    Text("Răspunsul ${RomanianNames.genitive(kidName)}", style = MaterialTheme.typography.titleMedium)
                    Text("„$reply”", style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (current.suggestions.isNotEmpty()) {
                SectionTitle("Canale propuse")
                SectionNote("Dintr-o listă aleasă de echipa Vatra. Uită-te și tu înainte.")
            }
            current.suggestions.forEach { suggestion ->
                SuggestionCard(suggestion, done = suggestion.item.target in approved, busy = actions.busy) {
                    onApprove(suggestion)
                }
            }
        }
        SecondaryButton(
            text = when {
                actions.busy -> "Așteaptă puțin…"
                current == null -> "Fă-l acum"
                else -> "Fă-l din nou acum"
            },
            enabled = !actions.busy,
            onClick = onBuild,
        )
    }
}

/** Conținutul comun: la treapta 3, copilul vede exact același lucru ca tutorele. */
@Composable
fun ProfileContent(profile: KidProfileOut) {
    val facts = profile.content.facts.associate { it.id to it.text }
    InfoCard {
        SecondaryText("Săptămâna din ${KidTexts.day(profile.weekStart).lowercase()}")
        Text(profile.content.summary, style = MaterialTheme.typography.bodyLarge)
        SecondaryText(
            if (profile.source == SOURCE_RULES) {
                "Făcut doar din cifre. Nu e un diagnostic și nu e o notă."
            } else {
                "Scris de un model AI, din cifrele de mai jos. Poate greși. Nu e un diagnostic și nu e o notă."
            },
        )
    }
    Notes("Interese", profile.content.interests, facts)
    Notes("Ce s-a schimbat", profile.content.changes, facts)
    Notes("Idei de discuție", profile.content.talkAbout, facts)
    if (facts.isNotEmpty()) {
        SectionTitle("Cifrele")
        InfoCard { Bullets(facts.values.toList()) }
    }
}

/** Fiecare observație arată cifrele din care vine. */
@Composable
private fun Notes(title: String, notes: List<ProfileNote>, facts: Map<String, String>) {
    if (notes.isEmpty()) return
    SectionTitle(title)
    GroupedList {
        notes.forEachIndexed { index, note ->
            if (index > 0) RowDivider(inset = false)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = VatraDimens.Gap, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(note.text, style = MaterialTheme.typography.bodyLarge)
                val basis = note.facts.mapNotNull(facts::get)
                if (basis.isNotEmpty()) SecondaryText("Din: ${basis.joinToString("; ")}")
            }
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: ChannelSuggestion, done: Boolean, busy: Boolean, onApprove: () -> Unit) {
    InfoCard {
        ItemRow(suggestion.item)
        SecondaryText(suggestion.why)
        SecondaryButton(text = if (done) "Aprobat" else "Aprobă canalul", enabled = !done && !busy, onClick = onApprove)
    }
}
