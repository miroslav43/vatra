package ro.vatra.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.R

/*
 * Componentele comune ale tuturor ecranelor Vatra. Mărimile și accentul vin din rol (VatraTheme).
 * Regula: o singură acțiune plină (BigButton) pe ecran; restul sunt SecondaryButton, rânduri sau linkuri.
 */

/** Înălțimea butonului roșu „Ajutor acum” pe ecranul bunicii. */
val HelpButtonHeight = 132.dp

/** Ecran cu titlu mare, „Înapoi” opțional și conținut care se derulează. */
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
            .padding(horizontal = VatraDimens.ScreenPadding)
            .padding(top = if (onBack != null) 4.dp else 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        if (onBack != null) BackLink(onBack)
        if (title != null) ScreenTitle(title)
        content()
    }
}

@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = modifier.semantics { heading() })
}

@Composable
fun BackLink(onBack: () -> Unit) {
    TextButton(
        onClick = onBack,
        contentPadding = PaddingValues(start = 0.dp, end = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(6.dp))
        Text("Înapoi", style = MaterialTheme.typography.labelMedium)
    }
}

/** Acțiunea principală a ecranului. Fără [color], ia accentul rolului. */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Color.Unspecified,
    @DrawableRes icon: Int? = null,
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        interactionSource = source,
        colors = ButtonDefaults.buttonColors(
            containerColor = color.takeOrElse { MaterialTheme.colorScheme.primary },
            contentColor = VatraColors.Paper,
        ),
        modifier = modifier.pressLift(source).fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
    ) { ButtonLabel(text, icon) }
}

/** Acțiune secundară: fundal în nuanța accentului, fără contur. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        interactionSource = source,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.pressLift(source).fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
    ) { ButtonLabel(text, icon) }
}

@Composable
private fun ButtonLabel(text: String, @DrawableRes icon: Int?) {
    if (icon != null) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
    }
    Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

/** Acțiune discretă, doar text („Renunț”, „Citesc mai târziu”). */
@Composable
fun SmallLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** „Ajutor acum”: uriaș la bunică, cât un buton înalt la ceilalți. Singurul buton roșu plin. */
@Composable
fun HelpNowButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val elder = LocalVatraStyle.current.isElder
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = source,
        shape = if (elder) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = VatraColors.Paper,
        ),
        modifier = modifier.pressLift(source).fillMaxWidth().heightIn(min = if (elder) HelpButtonHeight else 52.dp),
    ) {
        Text(
            "Ajutor acum",
            style = if (elder) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
    }
}

enum class MessageKind { INFO, ERROR, SUCCESS }

/** Un mesaj scurt, cu pictogramă. TalkBack îl citește când apare. */
@Composable
fun MessageBox(text: String, kind: MessageKind = MessageKind.INFO) {
    val scheme = MaterialTheme.colorScheme
    val (background, tint, icon) = when (kind) {
        MessageKind.INFO -> Triple(scheme.primaryContainer, scheme.primary, R.drawable.ic_info)
        MessageKind.ERROR -> Triple(scheme.errorContainer, scheme.error, R.drawable.ic_error)
        MessageKind.SUCCESS -> Triple(scheme.tertiaryContainer, scheme.tertiary, R.drawable.ic_check_circle)
    }
    Surface(
        color = background,
        contentColor = VatraColors.Ink,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(VatraDimens.Gap),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

/** Cardul alb al aplicației. [color] doar când cardul cere atenție (vezi VatraColors.*Container). */
@Composable
fun InfoCard(
    modifier: Modifier = Modifier,
    color: Color = VatraColors.Paper,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = color,
        contentColor = VatraColors.Ink,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
