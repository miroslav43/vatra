package ro.vatra.app.onboarding

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.HearthCard
import ro.vatra.ui.theme.HearthState
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/**
 * Primul ecran: ce face Vatra, apoi trei drumuri: intru cu contul meu („Am cont”, drumul principal), intru cu un cod
 * primit de la familie sau creez o familie nouă.
 * @param notice un mesaj de deasupra, de exemplu „Telefonul a fost scos din cont…”.
 * @param onDevEntry doar în debug: apăsare lungă pe foc.
 */
@Composable
fun WelcomeStep(
    onLogin: () -> Unit,
    onInvite: () -> Unit,
    onCreate: () -> Unit,
    notice: String? = null,
    onDevEntry: (() -> Unit)? = null,
) {
    VatraScreen(title = null) {
        notice?.let { MessageBox(it, MessageKind.INFO) }
        val press = if (onDevEntry != null) Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { onDevEntry() }) } else Modifier
        // Prima impresie: focul viu, cu urarea peste el; dedesubt, toate cele patru părți ale aplicației.
        HearthCard(
            state = HearthState.ATTENTION,
            title = "Bine ai venit în Vatra",
            detail = "Ține familia în siguranță, de la bunici la copii.",
            height = 260.dp,
            modifier = Modifier.padding(top = 8.dp).then(press),
        )
        GroupedList {
            ListRow("Apeluri și mesaje verificate", detail = "Îți spune când ceva pare o înșelătorie.", leading = { IconTile(R.drawable.ic_shield) })
            RowDivider()
            ListRow(
                "Ajutor acum",
                detail = "Un buton cheamă familia, chiar și fără internet.",
                leading = { IconTile(R.drawable.ic_favorite, VatraColors.Danger) },
            )
            RowDivider()
            ListRow(
                "Copiii, în siguranță online",
                detail = "Pe telefon, la televizor și în browser.",
                leading = { IconTile(R.drawable.ic_face, VatraColors.Indigo) },
            )
            RowDivider()
            ListRow(
                "Familia mai aproape",
                detail = "Planuri comune și vești o dată pe săptămână.",
                leading = { IconTile(R.drawable.ic_group, VatraColors.Orange) },
            )
        }
        Text(
            "Familia vede doar că ai nevoie de ajutor, nu ce vorbești.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        BigButton(text = "Am cont", onClick = onLogin)
        SecondaryButton(text = "Am un cod de invitație", onClick = onInvite)
        SecondaryButton(text = "Creez o familie nouă", onClick = onCreate)
        Text(
            "Creează o familie doar dacă ești primul care folosește Vatra.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
