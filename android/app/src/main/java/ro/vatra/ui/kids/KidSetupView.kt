package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.KidClaim
import ro.vatra.core.model.KidCreate
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PersonRef
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private const val NAME_MAX_LENGTH = 100

/**
 * Acordul tutorelui, apoi treapta. [person] e minorul din familie care se preia (`POST /kids/{id}/claim`);
 * null înseamnă un copil nou, fără telefon (`POST /kids`). Nimic nu pleacă fără bifa de acord.
 */
@Composable
fun KidSetupView(person: PersonRef?, onReady: (KidOut) -> Unit, onCancel: () -> Unit) {
    var agreed by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var tier by rememberSaveable { mutableStateOf<Int?>(null) }
    val actions = rememberKidActions()

    val title = if (person == null) "Adaugă un copil" else "Zona pentru ${person.displayName}"
    VatraScreen(title = title, onBack = onCancel) {
        SectionTitle("Înainte să începi")
        InfoCard { Bullets(KidTexts.CONSENT_POINTS) }
        GroupedList {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = agreed, role = SemanticsRole.Checkbox) { agreed = it }
                    .heightIn(min = VatraDimens.ButtonHeight)
                    .padding(VatraDimens.Gap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Checkbox(checked = agreed, onCheckedChange = null)
                Text("Sunt de acord și vreau să fiu tutorele copilului.", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (!agreed) {
            SmallLink("Renunț", onClick = onCancel)
            return@VatraScreen
        }
        if (person == null) {
            VatraField(
                value = name,
                onValueChange = { name = it.take(NAME_MAX_LENGTH) },
                label = "Numele copilului",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        }
        SectionTitle("Alege treapta")
        TierPicker(selected = tier, onSelect = { tier = it })
        SectionNote("Vârstele sunt doar un reper. O poți schimba oricând.")
        ActionMessages(actions)
        val chosen = tier
        val complete = chosen != null && (person != null || name.isNotBlank())
        BigButton(
            text = if (actions.busy) "Se pornește…" else "Pornește zona copilului",
            enabled = complete && !actions.busy,
            onClick = {
                if (chosen != null) {
                    actions.run(
                        success = null,
                        action = {
                            kidCall("pornirea zonei") {
                                if (person == null) createKid(KidCreate(name.trim(), chosen)) else claimKid(person.id, KidClaim(chosen))
                            }
                        },
                        onOk = onReady,
                    )
                }
            },
        )
        SmallLink("Renunț", onClick = onCancel)
    }
}
