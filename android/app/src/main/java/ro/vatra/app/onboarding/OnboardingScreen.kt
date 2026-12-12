package ro.vatra.app.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ro.vatra.ui.theme.VatraDimens

/**
 * Onboarding: codul de invitație → POST /invites/{code}/accept → Session.save(...).
 * STUB din WP-00b; implementarea în WP-C1 (plus permisiunea de notificări și numerele de telefon locale).
 * `onDone` se cheamă după ce sesiunea e salvată; Nav duce la ecranul rolului.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text("Codul de invitație (în lucru, WP-C1)", style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onDone) { Text("Mai departe") }
    }
}
