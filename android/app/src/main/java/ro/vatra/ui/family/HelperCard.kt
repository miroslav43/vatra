package ro.vatra.ui.family

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.PersonRef
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LocalVatraStyle
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SwitchRow
import ro.vatra.ui.theme.VatraColors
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
 * Un om de sprijin din listă: locul lui („Anunțat primul”), săgețile de mutat și „Scoate din listă”.
 * [timeNote]: nota discretă despre ora la el („Acum e noapte la Ioana (03:10)”), din `GET /me/family`.
 * Dacă e deja salvat pe server: comutatorul „Trimite automat la risc mare” (acordul), rezumatul săptămânal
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
    GroupedList {
        ListRow(
            title = person.displayName,
            detail = listOfNotNull(orderLabel(position), timeNote).joinToString("\n"),
            leading = { Avatar(person.displayName, person.id) },
            trailing = if (count > 1) ({ MoveButtons(person.displayName, position, count, busy, actions.onMove) }) else null,
        )
        RowDivider(inset = false)
        if (saved) {
            SavedHelperRows(person, grant, summary, phone, busy, actions)
        } else {
            SecondaryText(
                "Nou în listă. Apasă „Salvează” mai jos.",
                modifier = Modifier.padding(horizontal = VatraDimens.Gap, vertical = 14.dp),
            )
        }
        RowDivider(inset = false)
        ListRow(title = "Scoate din listă", titleColor = MaterialTheme.colorScheme.error, onClick = actions.onRemove, trailing = {})
    }
}

@Composable
private fun SavedHelperRows(
    person: PersonRef,
    grant: ConsentOut?,
    summary: ConsentOut?,
    phone: String?,
    busy: Boolean,
    actions: HelperCardActions,
) {
    SwitchRow(
        title = "Trimite automat la risc mare",
        detail = consentText(person.displayName, grant),
        checked = grant?.autoSend == true,
        enabled = !busy,
        onChange = actions.onAutoSend,
    )
    if (grant == null) {
        RowDivider(inset = false)
        ListRow(title = "Permite cererile, doar când le trimit eu", enabled = !busy, onClick = actions.onAllowManual)
    }
    actions.onSummary?.let { onSummary ->
        RowDivider(inset = false)
        SwitchRow(
            title = "Trimite-i un rezumat săptămânal",
            detail = "Doar numere: câte mesaje ai verificat, câte avertizări și câte cereri de ajutor. Fără mesaje, fără nume, fără ore.",
            checked = summary != null,
            enabled = !busy,
            onChange = onSummary,
        )
    }
    RowDivider(inset = false)
    ListRow(
        title = if (phone == null) "Scrie numărul ${RomanianNames.genitive(person.displayName)}" else "Numărul de telefon",
        detail = if (phone == null) "Ca să suni cu o singură atingere" else "$phone · doar pe acest telefon",
        onClick = actions.onPhone,
    )
}

private fun consentText(name: String, grant: ConsentOut?): String = when {
    grant == null -> "Acum nu-i pleacă nicio cerere de ajutor, doar „Ajutor acum”."
    grant.autoSend -> "Dacă Vatra vede un pericol mare, îi cere singură ajutorul ${RomanianNames.genitive(name)}."
    else -> "Cererea de ajutor pleacă doar când o trimiți tu."
}

@Composable
private fun MoveButtons(name: String, position: Int, count: Int, busy: Boolean, onMove: (Int) -> Unit) {
    Row {
        MoveButton("Mută mai sus: $name", up = true, enabled = position > 1 && !busy) { onMove(-1) }
        MoveButton("Mută mai jos: $name", up = false, enabled = position < count && !busy) { onMove(1) }
    }
}

@Composable
private fun MoveButton(description: String, up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(LocalVatraStyle.current.iconTile + 10.dp)) {
        Icon(
            painterResource(R.drawable.ic_expand_more),
            contentDescription = description,
            tint = if (enabled) MaterialTheme.colorScheme.primary else VatraColors.Separator,
            modifier = Modifier.size(30.dp).rotate(if (up) 180f else 0f),
        )
    }
}
