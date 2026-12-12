package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.ChannelSuggestion
import ro.vatra.core.model.KidProfileOut
import ro.vatra.core.model.PortraitKind
import ro.vatra.core.model.ProfileNote
import ro.vatra.core.model.TraitNote
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

private const val SOURCE_RULES = "RULES"
private const val THEME_FACT = "theme:"            // ca THEME_PREFIX din backend/app/kids/profile_facts.py
private const val VIDEO_THEME_FACT = "theme:video:"

/** „Ce vede Vatra”: profilul săptămânii, cu răspunsul copilului și canalele propuse. */
@Composable
internal fun AiProfilePart(
    kidName: String,
    current: KidProfileOut?,
    approved: Set<String>,
    busy: Boolean,
    onApprove: (ChannelSuggestion) -> Unit,
    onBuild: () -> Unit,
    onHeavySearches: (() -> Unit)? = null,
) {
    if (current == null) {
        EmptyState(
            R.drawable.ic_visibility,
            "Încă nu e un profil",
            "${KidAgentTexts.WHEN_MADE} Pornește de la ce a văzut $kidName.",
        )
    } else {
        ProfileContent(current, onHeavySearches = onHeavySearches)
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
            SuggestionCard(suggestion, done = suggestion.item.target in approved, busy = busy) { onApprove(suggestion) }
        }
    }
    SecondaryButton(
        text = when {
            busy -> "Așteaptă puțin…"
            current == null -> "Fă-l acum"
            else -> "Fă-l din nou acum"
        },
        enabled = !busy,
        onClick = onBuild,
    )
    SectionNote("Poate dura un minut.")
}

/**
 * Conținutul comun: la treapta 3, copilul vede exact același lucru ca tutorele; [forKid] schimbă doar titlurile.
 * [onHeavySearches]: doar la tutore, linkul spre căutările pe teme grele din istoric.
 */
@Composable
fun ProfileContent(profile: KidProfileOut, forKid: Boolean = false, onHeavySearches: (() -> Unit)? = null) {
    val content = profile.content
    val facts = content.facts.associate { it.id to it.text }
    InfoCard {
        SecondaryText(weekText(profile))
        Text(content.summary, style = MaterialTheme.typography.bodyLarge)
        SecondaryText(
            if (profile.source == SOURCE_RULES) {
                "Făcut doar din cifre. Nu e un diagnostic și nu e o notă."
            } else {
                "Scris de AI, din cifrele de mai jos. Poate greși. Nu e un diagnostic și nu e o notă."
            },
        )
    }
    PortraitKind.entries.forEach { kind ->
        val notes = content.portrait.filter { it.kind == kind }.map { ProfileNote(it.text, it.facts) }
        Notes(KidAgentTexts.portraitTitle(kind, forKid), notes, facts)
    }
    Traits(content.traits, facts)
    Notes("Interese", content.interests, facts)
    Notes("Ce s-a schimbat", content.changes, facts)
    Notes("Idei de discuție", content.talkAbout, facts)
    if (facts.isNotEmpty()) {
        SectionTitle("Cifrele")
        InfoCard { Bullets(facts.values.toList()) }
        // Căutările pe teme grele (nu și minutele de video): istoricul arată exact care au fost.
        val heavy = facts.keys.any { it.startsWith(THEME_FACT) && !it.startsWith(VIDEO_THEME_FACT) }
        if (heavy && onHeavySearches != null) SmallLink("Vezi căutările pe teme grele", onClick = onHeavySearches)
    }
}

internal fun weekText(profile: KidProfileOut): String = "Săptămâna din ${KidTexts.day(profile.weekStart).lowercase()}"

/** Fiecare observație arată cifrele din care vine. */
@Composable
private fun Notes(title: String, notes: List<ProfileNote>, facts: Map<String, String>) {
    if (notes.isEmpty()) return
    SectionTitle(title)
    GroupedList {
        notes.forEachIndexed { index, note ->
            if (index > 0) RowDivider(inset = false)
            NoteRow {
                Text(note.text, style = MaterialTheme.typography.bodyLarge)
                Basis(note.facts, facts)
            }
        }
    }
}

/** Trăsăturile, pe aceeași scală pe care o folosește și părintele. */
@Composable
private fun Traits(traits: List<TraitNote>, facts: Map<String, String>) {
    if (traits.isEmpty()) return
    SectionTitle("Trăsături")
    GroupedList {
        traits.forEachIndexed { index, note ->
            if (index > 0) RowDivider(inset = false)
            NoteRow {
                TraitScale(note.trait, note.level)
                if (note.text.isNotBlank()) Text(note.text, style = MaterialTheme.typography.bodyLarge)
                Basis(note.facts, facts)
            }
        }
    }
    SectionNote(KidAgentTexts.NOT_GRADES)
}

@Composable
internal fun NoteRow(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VatraDimens.Gap, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
private fun Basis(ids: List<String>, facts: Map<String, String>) {
    val basis = ids.mapNotNull(facts::get)
    if (basis.isNotEmpty()) SecondaryText("Din: ${basis.joinToString("; ")}")
}

@Composable
private fun SuggestionCard(suggestion: ChannelSuggestion, done: Boolean, busy: Boolean, onApprove: () -> Unit) {
    InfoCard {
        ItemRow(suggestion.item)
        SecondaryText(suggestion.why)
        SecondaryButton(text = if (done) "Aprobat" else "Aprobă canalul", enabled = !done && !busy, onClick = onApprove)
    }
}
