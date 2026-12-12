package ro.vatra.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.VatraDimens

/**
 * Alegerea rolului: DOAR intrare de dezvoltare (ecranele fără server și fără sesiune). Se ajunge aici
 * din onboarding, cu linkul „Dezvoltare” (doar în debug), sau cu
 * `adb shell am start -n ro.vatra/.app.MainActivity --es ro.vatra.route rolePicker` (doar în debug).
 * Pornirea reală e onboarding-ul: rolul vine din codul de invitație.
 */
@Composable
fun RolePickerScreen(nav: NavController) {
    Column(
        modifier = Modifier.fillMaxSize().padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text("Bine ai venit în Vatra", style = MaterialTheme.typography.headlineMedium)
        Text("Cine folosește acest telefon?", style = MaterialTheme.typography.bodyLarge)
        RoleButton("Sunt sprijinit(ă) de familie") { nav.navigate(Routes.startFor(Role.ELDER)) }
        RoleButton("Ajut pe cineva din familie") { nav.navigate(Routes.startFor(Role.ADULT)) }
        RoleButton("Sunt minor, am scutul") { nav.navigate(Routes.startFor(Role.MINOR)) }
        OutlinedButton(
            onClick = { nav.navigate(Routes.onboarding) },
            modifier = Modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
        ) {
            Text("Am un cod de invitație")
        }
    }
}

@Composable
private fun RoleButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight)) {
        Text(label)
    }
}
