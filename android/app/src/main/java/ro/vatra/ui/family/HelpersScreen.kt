package ro.vatra.ui.family

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.app.Routes
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraScreen

/** Ecranul „Oamenii mei de sprijin”, din meniul fiecărui rol. Logica e în [HelpersEditor]. */
@Composable
fun HelpersScreen(nav: NavController) {
    VatraScreen(title = "Oamenii mei de sprijin", onBack = { nav.popBackStack() }) {
        HelpersEditor(onOpenConsents = { nav.navigate(Routes.consents) })
        SmallLink("Familia mea", onClick = { nav.navigate(Routes.family) })
    }
}
