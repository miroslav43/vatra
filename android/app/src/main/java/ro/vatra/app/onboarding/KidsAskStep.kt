package ro.vatra.app.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.ui.kids.KidSetupView
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraScreen

/**
 * „Ai copii?”, după crearea familiei și înainte de „Invită-ți familia”. „Adaugă un copil” deschide același
 * ecran ca „Copiii mei”; după un copil se poate adăuga încă unul. „Nu acum” îl lasă pe mai târziu.
 */
@Composable
fun KidsAskStep(onNext: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var added by remember { mutableStateOf(emptyList<String>()) }
    if (adding) {
        KidSetupView(
            person = null,
            onReady = { kid ->
                added = added + kid.displayName
                adding = false
            },
            onCancel = { adding = false },
        )
        return
    }
    KidsAskContent(added = added, onAdd = { adding = true }, onNext = onNext)
}

@Composable
fun KidsAskContent(added: List<String>, onAdd: () -> Unit, onNext: () -> Unit) {
    VatraScreen(title = "Ai copii?") {
        Text(
            "Dacă ai copii, adaugă-i acum. Fiecare copil are zona lui de siguranță și un cont al lui, " +
                "pe care îl faci tu. Poți adăuga și mai târziu, din „Copiii mei”.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (added.isNotEmpty()) MessageBox("Ai adăugat: ${added.joinToString(", ")}.", MessageKind.SUCCESS)
        if (added.isEmpty()) {
            BigButton(text = "Adaugă un copil", onClick = onAdd)
            SmallLink("Nu acum", onClick = onNext)
        } else {
            BigButton(text = "Mai departe", onClick = onNext)
            SecondaryButton(text = "Adaugă încă un copil", onClick = onAdd)
        }
    }
}
