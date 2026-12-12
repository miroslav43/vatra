package ro.vatra.sensors.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ScreenTitle
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraDimens

/** „Verific mesajul…” cât rulează OCR-ul și verificarea. */
@Composable
internal fun WorkingScreen() {
    Column(
        modifier = Modifier.fillMaxSize().padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(56.dp))
        Text("Verific mesajul…", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            "Durează câteva secunde.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

/** Un mesaj mare și unul sau două butoane (fără sesiune, eroare). */
@Composable
internal fun MessageScreen(
    title: String,
    body: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        ScreenTitle(title, modifier = Modifier.padding(top = 20.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge)
        BigButton(primaryLabel, onClick = onPrimary)
        if (secondaryLabel != null) SecondaryButton(secondaryLabel, onClick = onSecondary)
    }
}
