package ro.vatra.ui.helper

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * O cerere de ajutor: „Sun-o acum” (accept + ACTION_DIAL) și „E în siguranță” (close).
 * STUB din WP-00b; implementarea în WP-C1.
 */
@Composable
fun RequestScreen(nav: NavController, incidentId: String) {
    StubScreen(title = "Cererea $incidentId", owner = "WP-C1")
}
