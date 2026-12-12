package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.Trait
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.VatraColors

/*
 * Scala trăsăturilor, de la puțin la mult: aceeași în profilul părintelui (de ales) și în cel făcut de AI (de citit).
 */

/** Doar de citit. Treapta e scrisă și în cuvinte, iar TalkBack citește tot dintr-o dată. */
@Composable
internal fun TraitScale(trait: Trait, level: Int?) {
    val words = level?.let(KidAgentTexts::level) ?: "Nu știu încă"
    Column(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${trait.label}: $words" },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(trait.label, style = MaterialTheme.typography.titleMedium)
        SecondaryText(words)
        if (level != null) {
            Scale(modifier = Modifier.padding(top = 6.dp)) { step -> ScaleStep(step == level, Modifier.weight(1f)) }
        }
    }
}

/** De ales: fiecare treaptă e o țintă de 48 dp. [onSelect] cu null șterge alegerea. */
@Composable
internal fun TraitPicker(trait: Trait, level: Int?, enabled: Boolean, onSelect: (Int?) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(trait.label, style = MaterialTheme.typography.titleMedium)
                SecondaryText(level?.let(KidAgentTexts::level) ?: "Nealeasă")
            }
            if (level != null) {
                RowAction("Șterge", enabled = enabled, spoken = "Șterge alegerea: ${trait.label}") { onSelect(null) }
            }
        }
        Scale(modifier = Modifier.selectableGroup()) { step ->
            ScaleStep(
                selected = step == level,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(selected = step == level, enabled = enabled, role = SemanticsRole.RadioButton) { onSelect(step) }
                    .semantics { contentDescription = "${trait.label}: ${KidAgentTexts.level(step)}" },
            )
        }
    }
}

@Composable
private fun Scale(modifier: Modifier = Modifier, step: @Composable RowScope.(Int) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = modifier.fillMaxWidth()) { KidAgentTexts.LEVELS.forEach { step(it) } }
        // Capetele scalei sunt deja în descrierea fiecărei trepte.
        Row(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SecondaryText("puțin")
            SecondaryText("mult")
        }
    }
}

@Composable
private fun ScaleStep(selected: Boolean, modifier: Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            painterResource(if (selected) R.drawable.ic_check_circle_fill else R.drawable.ic_circle),
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else VatraColors.Outline,
            modifier = Modifier.size(26.dp),
        )
    }
}
