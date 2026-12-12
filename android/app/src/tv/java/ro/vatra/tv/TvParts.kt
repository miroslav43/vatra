package ro.vatra.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * Piesele ecranelor de televizor: totul se alege din telecomandă, iar ce e ales se vede de departe
 * (chenar galben și puțin mai mare). Fără biblioteca Compose pentru TV: `clickable` răspunde la butonul din mijloc.
 */

/** Orice se poate alege: cardurile și butoanele. */
@Composable
fun TvChoice(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = TvColors.Card,
    shape: Shape = RoundedCornerShape(14.dp),
    enabled: Boolean = true,
    onFocus: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "focus")
    Box(
        modifier = modifier
            .scale(scale)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clip(shape)
            .background(color)
            .border(4.dp, if (focused) TvColors.Focus else Color.Transparent, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick),
        content = content,
    )
}

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    TvChoice(
        onClick = onClick,
        enabled = enabled,
        color = if (primary) TvColors.Ember else TvColors.CardHigh,
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) TvColors.Text else TvColors.TextSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp, vertical = 14.dp),
        )
    }
}

/** Ecran de citit: titlu, text care se derulează cu sus/jos și butoane fixe jos. Primul buton are focusul. */
@Composable
fun TvReadScreen(
    title: String,
    buttons: @Composable RowScope.(first: Modifier) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    FocusOnStart(first)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin)
            .onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionDown -> SCROLL_STEP
                    Key.DirectionUp -> -SCROLL_STEP
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) scope.launch { scroll.scrollTo(scroll.value + step) }
                true
            },
        verticalArrangement = Arrangement.spacedBy(TvDimens.Gap),
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap), modifier = Modifier.padding(4.dp)) {
            buttons(Modifier.focusRequester(first))
        }
    }
}

/** Un rând din listele „cum funcționează”. */
@Composable
fun TvBullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("•", style = MaterialTheme.typography.bodyLarge, color = TvColors.Focus)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun TvNote(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Text(text, style = MaterialTheme.typography.bodyLarge, color = TvColors.Focus, modifier = modifier)
}

/** Eticheta din colțul unui card din listă (durata sau „Cer voie”); niciodată peste player. */
@Composable
fun CornerLabel(text: String, strong: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (strong) TvColors.Night else TvColors.Text,
        modifier = modifier
            .padding(8.dp)
            .background(if (strong) TvColors.Focus else TvColors.Night, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Cere focusul după primul cadru, când lista și-a așezat deja elementele. [key] nou: îl cere din nou. */
@Composable
fun FocusOnStart(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(requester, key) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { requester.requestFocus() }   // elementul poate lipsi: lista încă se încarcă
    }
}

private const val SCROLL_STEP = 160
