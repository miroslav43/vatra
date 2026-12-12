package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ro.vatra.R
import ro.vatra.core.model.Avoid
import ro.vatra.core.model.ParentProfile
import ro.vatra.core.model.ParentProfileOut
import ro.vatra.core.model.Trait
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.formatLocalTime

/** „Ce știi tu”: profilul scris de părinte, de citit, sau îndemnul să-l scrie. */
@Composable
internal fun ParentProfilePart(parent: ParentProfileOut?, onEdit: () -> Unit) {
    if (parent == null) {
        EmptyState(
            R.drawable.ic_face,
            "Încă nu ai scris profilul",
            "Spune ce îi place copilului, ce vrei să încurajezi și ce să evite. Vatra ține cont de el când hotărăște.",
        ) { BigButton("Scrie profilul", onClick = onEdit) }
        SectionNote(KidAgentTexts.KID_KNOWS)
        return
    }
    SecondaryText(listOfNotNull("Scris", parent.updatedBy?.let { "de $it," }, formatLocalTime(parent.updatedAt)).joinToString(" "))
    val fields = fields(parent.profile)
    if (fields.isNotEmpty()) {
        GroupedList {
            fields.forEachIndexed { index, (label, value) ->
                if (index > 0) RowDivider(inset = false)
                NoteRow {
                    SecondaryText(label)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    val traits = Trait.entries.filter { it in parent.profile.traits }
    if (traits.isNotEmpty()) {
        SectionTitle("Trăsături")
        GroupedList {
            traits.forEachIndexed { index, trait ->
                if (index > 0) RowDivider(inset = false)
                NoteRow { TraitScale(trait, parent.profile.traits[trait]) }
            }
        }
    }
    SecondaryButton("Schimbă", onClick = onEdit)
    SectionNote(KidAgentTexts.KID_KNOWS)
}

/** Doar câmpurile completate, în ordinea din formular. */
private fun fields(profile: ParentProfile): List<Pair<String, String>> {
    val avoid = listOf(profile.avoid.joinToString(", ", transform = Avoid::label), profile.avoidMore)
    return listOf(
        "Vârsta" to profile.age?.let { "$it ani" }.orEmpty(),
        "Ce îi place" to profile.likes,
        "Ce vrei să încurajezi" to profile.encourage,
        "Ce să evite" to avoid.filter(String::isNotBlank).joinToString("\n"),
        "Ce îl sperie sau îl supără" to profile.sensitive,
        "Altceva de știut" to profile.notes,
    ).filter { (_, value) -> value.isNotBlank() }
}
