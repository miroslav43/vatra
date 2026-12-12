package ro.vatra.sensors.share

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/** Butoanele mari ale ecranelor din senzori (partajare și avertizarea din apel). */
@Composable
internal fun PrimaryBigButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = VatraColors.Ember,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = VatraColors.Paper),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SecondaryBigButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
        border = BorderStroke(width = 2.dp, color = VatraColors.Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = VatraColors.Ink),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}
