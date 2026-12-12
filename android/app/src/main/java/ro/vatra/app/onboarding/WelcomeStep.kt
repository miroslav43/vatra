package ro.vatra.app.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

/** Primul ecran: intru cu un cod primit de la familie sau creez o familie nouă. */
@Composable
fun WelcomeStep(onInvite: () -> Unit, onCreate: () -> Unit) {
    VatraScreen(title = "Bine ai venit în Vatra") {
        Text(
            "Vatra te ajută când cineva încearcă să te păcălească. Familia află doar că ai nevoie de ajutor, " +
                "nu ce vorbești sau ce citești.",
            style = MaterialTheme.typography.bodyLarge,
        )
        BigButton(text = "Am un cod de invitație", onClick = onInvite)
        SecondaryButton(text = "Creez o familie nouă", onClick = onCreate)
        Text(
            "Alege „Creez o familie nouă” doar dacă ești primul din familie care folosește Vatra. " +
                "Apoi îi inviți pe ceilalți.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
