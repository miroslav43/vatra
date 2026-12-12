package ro.vatra.ui.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Componente comune pentru ecranele Vatra: butoane mari, mesaje clare, un singur stil.
 * Gândite pentru bunică: text mare, ținte mari de apăsat, o singură acțiune principală pe ecran.
 */

/** Înălțimea butonului roșu „Ajutor acum”. */
val HelpButtonHeight = 160.dp

/** Ecran cu titlu, buton „Înapoi” opțional și conținut care se derulează. */
@Composable
fun VatraScreen(
    title: String?,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        if (onBack != null) BackLink(onBack)
        if (title != null) Text(title, style = MaterialTheme.typography.headlineMedium)
        content()
    }
}

@Composable
fun BackLink(onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text("← Înapoi", style = MaterialTheme.typography.labelLarge) }
}

/** Acțiunea principală a ecranului. */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = VatraColors.Ember,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = VatraColors.Paper),
        modifier = modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** Acțiune secundară, cu contur. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** Intrare mică, discretă (Jurnal, „Ce se trimite despre mine”). */
@Composable
fun SmallLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** Butonul uriaș, roșu, „Ajutor acum”. */
@Composable
fun HelpNowButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = VatraColors.Danger, contentColor = VatraColors.Paper),
        modifier = modifier.fillMaxWidth().heightIn(min = HelpButtonHeight),
    ) {
        Text("Ajutor acum", fontSize = 40.sp, lineHeight = 48.sp, textAlign = TextAlign.Center)
    }
}

enum class MessageKind { INFO, ERROR, SUCCESS }

/** Un mesaj scurt, pe fundal colorat (eroare, informație sau confirmare). */
@Composable
fun MessageBox(text: String, kind: MessageKind = MessageKind.INFO) {
    val background = when (kind) {
        MessageKind.INFO -> VatraColors.CalmContainer
        MessageKind.ERROR -> VatraColors.DangerContainer
        MessageKind.SUCCESS -> VatraColors.PaperMuted
    }
    Surface(color = background, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(VatraDimens.Gap))
    }
}

/** Un card simplu, cu fundal gri deschis. */
@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = VatraColors.PaperMuted, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
fun LoadingBlock(text: String = "Se încarcă…") {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = VatraDimens.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
