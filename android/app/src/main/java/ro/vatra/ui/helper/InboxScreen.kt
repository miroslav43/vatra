package ro.vatra.ui.helper

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * Cererile pentru omul de sprijin (GET /inbox, polling la 3 s cât ecranul e deschis) și starea scutului.
 * STUB din WP-00b; implementarea în WP-C1. Deschiderea unei cereri: nav.navigate(Routes.request(id)).
 */
@Composable
fun HelperInboxScreen(nav: NavController) {
    StubScreen(title = "Cereri de ajutor", owner = "WP-C1")
}
