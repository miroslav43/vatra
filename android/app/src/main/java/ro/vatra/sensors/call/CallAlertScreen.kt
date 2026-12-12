package ro.vatra.sensors.call

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ro.vatra.core.model.Risk
import ro.vatra.sensors.share.Banner
import ro.vatra.sensors.share.PrimaryBigButton
import ro.vatra.sensors.share.SecondaryBigButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/**
 * Ecranul de rezervă al avertizării din apel, când overlay-ul de accesibilitate nu e disponibil.
 * Se deschide din notificarea cu prioritate mare (ShareActivity cu CallAlerts.ACTION_SHOW).
 */
@Composable
fun CallAlertScreen(alert: CallAlert, onPrimary: () -> Unit, onSkip: () -> Unit, onCorrect: () -> Unit) {
    val high = alert.risk != Risk.MEDIUM
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Banner(
            text = alert.headline,
            background = if (high) VatraColors.DangerContainer else VatraColors.EmberContainer,
            color = if (high) VatraColors.Danger else VatraColors.Ember,
        )
        if (alert.detail.isNotBlank()) Text(alert.detail, style = MaterialTheme.typography.bodyLarge)
        PrimaryBigButton(label = alert.primaryLabel, onClick = onPrimary)
        if (alert.showSkip) SecondaryBigButton(label = "Sar peste", onClick = onSkip)
        if (alert.showCorrection) SmallLink(text = CallAlerts.CORRECTION_LABEL, onClick = onCorrect)
    }
}
