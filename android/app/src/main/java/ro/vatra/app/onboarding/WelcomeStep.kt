package ro.vatra.app.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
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
 * @param onDevEntry doar în debug: apăsare lungă pe logo.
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
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Logo(onDevEntry)
            Text(
                "Bine ai venit în Vatra",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Te ajută când cineva încearcă să te păcălească.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        GroupedList {
            ListRow("Verifică apeluri și mesaje", detail = "Îți spune când ceva pare o înșelătorie.", leading = { IconTile(R.drawable.ic_shield) })
            RowDivider()
            ListRow(
                "Cheamă familia la nevoie",
                detail = "Un singur buton, chiar și fără internet.",
                leading = { IconTile(R.drawable.ic_favorite, VatraColors.Danger) },
            )
            RowDivider()
            ListRow(
                "Nu spune ce vorbești",
                detail = "Familia află doar că ai nevoie de ajutor.",
                leading = { IconTile(R.drawable.ic_lock, VatraColors.InkSecondary) },
            )
        }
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

@Composable
private fun Logo(onDevEntry: (() -> Unit)?) {
    val press = if (onDevEntry != null) Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { onDevEntry() }) } else Modifier
    Box(
        modifier = Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(colorResource(R.color.ic_launcher_background))
            .then(press),
        contentAlignment = Alignment.Center,
    ) {
        // Desenul pictogramei adaptive are margini: partea vizibilă e 72 din 108.
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(132.dp))
    }
}
