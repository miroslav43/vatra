package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.ChannelSuggestion
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidProfileOut
import ro.vatra.core.model.ProfileNote
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

private const val NOT_FOUND = 404
private const val SOURCE_RULES = "RULES"
private const val THEME_FACT = "theme:"            // ca THEME_PREFIX din backend/app/kids/profile_facts.py
private const val VIDEO_THEME_FACT = "theme:video:"

/** Profilul săptămânii, cum îl vede tutorele, cu canalele propuse și răspunsul copilului. */
@Composable
fun KidProfileView(kid: KidOut, onBack: () -> Unit, onHeavySearches: (() -> Unit)? = null) {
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

    VatraScreen(title = "Profilul săptămânii", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        val current = profile
        if (current == null && !missing) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (current == null) {
            Text(
                "Încă nu e un profil. Se face o dată pe săptămână, din ce a văzut ${kid.displayName}.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            ProfileContent(current, onHeavySearches)
            current.kidReply?.let { reply ->
                ColorCard(VatraColors.CalmContainer) {
                    Text("Răspunsul ${RomanianNames.genitive(kid.displayName)}", style = MaterialTheme.typography.titleMedium)
                    Text("„$reply”", style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (current.suggestions.isNotEmpty()) {
                Text("Canale propuse", style = MaterialTheme.typography.titleLarge)
                Text("Dintr-o listă aleasă de echipa Vatra. Uită-te și tu înainte.", style = MaterialTheme.typography.bodyMedium)
            }
            current.suggestions.forEach { suggestion ->
                SuggestionCard(suggestion, done = suggestion.item.target in approved, busy = actions.busy) {
                    val item = suggestion.item
                    actions.run("Am aprobat canalul „${item.title}”.", {
                        kidCall("canalul propus") { approve(kid.id, ApprovalCreate(item.kind, item.target, topic = suggestion.topic)) }
                    }) { approved = approved + item.target }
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
            onClick = {
                actions.run(null, { kidCall("profilul nou") { buildProfile(kid.id) } }) {
                    profile = it
                    missing = false
                }
            },
        )
    }
}

/** Conținutul comun: la treapta 3, copilul vede exact același lucru ca tutorele. */
@Composable
fun ProfileContent(profile: KidProfileOut, onHeavySearches: (() -> Unit)? = null) {
    val facts = profile.content.facts.associate { it.id to it.text }
    InfoCard {
        Text("Săptămâna din ${KidTexts.day(profile.weekStart).lowercase()}", style = MaterialTheme.typography.titleMedium)
        Text(profile.content.summary, style = MaterialTheme.typography.bodyLarge)
        Text(
            if (profile.source == SOURCE_RULES) {
                "Făcut doar din cifre. Nu e un diagnostic și nu e o notă."
            } else {
                "Scris de un model AI, din cifrele de mai jos. Poate greși. Nu e un diagnostic și nu e o notă."
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Notes("Interese", profile.content.interests, facts)
    Notes("Ce s-a schimbat", profile.content.changes, facts)
    Notes("Idei de discuție", profile.content.talkAbout, facts)
    if (facts.isNotEmpty()) {
        InfoCard {
            Text("Cifrele", style = MaterialTheme.typography.titleLarge)
            Bullets(facts.values.toList())
            // Căutările pe teme grele (nu și minutele de video): istoricul arată exact care au fost.
            val heavy = facts.keys.any { it.startsWith(THEME_FACT) && !it.startsWith(VIDEO_THEME_FACT) }
            if (heavy && onHeavySearches != null) SmallLink("Vezi căutările pe teme grele", onClick = onHeavySearches)
        }
    }
}

/** Fiecare observație arată cifrele din care vine. */
@Composable
private fun Notes(title: String, notes: List<ProfileNote>, facts: Map<String, String>) {
    if (notes.isEmpty()) return
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleLarge)
        notes.forEach { note ->
            Text(note.text, style = MaterialTheme.typography.bodyLarge)
            val basis = note.facts.mapNotNull(facts::get)
            if (basis.isNotEmpty()) Text("Din: ${basis.joinToString("; ")}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: ChannelSuggestion, done: Boolean, busy: Boolean, onApprove: () -> Unit) {
    InfoCard {
        ItemRow(suggestion.item)
        Text(suggestion.why, style = MaterialTheme.typography.bodyMedium)
        BigButton(
            text = if (done) "Aprobat" else "Aprobă",
            enabled = !done && !busy,
            color = VatraColors.Calm,
            onClick = onApprove,
        )
    }
}
