package ro.vatra.ui.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.PersonRef
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraDimens

/** Ce se poate face pe cardul unui om de sprijin. */
data class HelperCardActions(
    val onMove: (Int) -> Unit,
    val onRemove: () -> Unit,
    val onAutoSend: (Boolean) -> Unit,
    val onAllowManual: () -> Unit,
    val onPhone: () -> Unit,
    val onSummary: ((Boolean) -> Unit)? = null,  // rezumatul săptămânal; null = nu se poate (minor)
)

/**
 * Un om de sprijin din listă: locul lui („Anunțat primul”), „Mai sus” / „Mai jos” / „Scoate din listă”.
 * [timeNote]: nota discretă despre ora la el („Acum e noapte la Ioana (03:10)”), din `GET /me/family`.
 * Dacă e deja salvat pe server: comutatorul „Cererea de ajutor pleacă automat la risc mare” (acordul)
 * și numărul de telefon, ținut doar pe acest telefon.
 */
@Composable
fun HelperCard(
    person: PersonRef,
    position: Int,
    count: Int,
    saved: Boolean,
    grant: ConsentOut?,
    phone: String?,
    busy: Boolean,
    actions: HelperCardActions,
    timeNote: String? = null,
    summary: ConsentOut? = null,
) {
    InfoCard {
        Text("$position. ${person.displayName}", style = MaterialTheme.typography.titleLarge)
        Text(orderLabel(position), style = MaterialTheme.typography.bodyMedium)
        timeNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CompactButton("↑ Mai sus", enabled = position > 1 && !busy, modifier = Modifier.weight(1f)) { actions.onMove(-1) }
            CompactButton("↓ Mai jos", enabled = position < count && !busy, modifier = Modifier.weight(1f)) { actions.onMove(1) }
        }
        SmallLink("Scoate din listă", onClick = actions.onRemove)
        if (!saved) {
            Text("Nou: apasă „Salvează” mai jos.", style = MaterialTheme.typography.bodyMedium)
            return@InfoCard
        }
        AutoSendRow(checked = grant?.autoSend == true, enabled = !busy, onChange = actions.onAutoSend)
        Text(consentText(person.displayName, grant), style = MaterialTheme.typography.bodyMedium)
        if (grant == null) SmallLink("Permite cererile, doar când le trimit eu", onClick = actions.onAllowManual)
        actions.onSummary?.let { onSummary ->
            SummaryRow(person.displayName, checked = summary != null, enabled = !busy, onChange = onSummary)
        }
        PhoneRow(person.displayName, phone, actions.onPhone)
    }
}

/** „Trimite-i lui Andrei un rezumat săptămânal (doar numere)”: acordul ALL_GOOD. */
@Composable
private fun SummaryRow(name: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VatraDimens.ButtonHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(
            "Trimite-i ${RomanianNames.genitive(name)} un rezumat săptămânal (doar numere)",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
    if (checked) {
        Text(
            "O dată pe săptămână: câte mesaje ai verificat, câte avertizări și câte cereri de ajutor. " +
                "Fără mesaje, fără nume, fără ore.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun consentText(name: String, grant: ConsentOut?): String = when {
    grant == null -> "Acum nu-i pleacă nicio cerere de ajutor, doar „Ajutor acum”."
    grant.autoSend -> "Dacă Vatra vede un pericol mare, îi cere singură ajutorul ${RomanianNames.genitive(name)}."
    else -> "Cererea de ajutor pleacă doar când o trimiți tu."
}

@Composable
private fun AutoSendRow(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VatraDimens.ButtonHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(
            "Cererea de ajutor pleacă automat la risc mare",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun PhoneRow(name: String, phone: String?, onPhone: () -> Unit) {
    if (phone == null) {
        SecondaryButton(text = "Scrie numărul ${RomanianNames.genitive(name)}", onClick = onPhone)
    } else {
        Text("Telefon: $phone (doar pe acest telefon)", style = MaterialTheme.typography.bodyMedium)
        SmallLink("Schimbă numărul", onClick = onPhone)
    }
}

@Composable
private fun CompactButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = VatraDimens.ButtonHeight),
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}
