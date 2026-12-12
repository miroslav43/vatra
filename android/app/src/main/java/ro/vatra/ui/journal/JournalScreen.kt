package ro.vatra.ui.journal

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * Jurnalul de transparență: ce semnal a plecat despre mine, către cine și când (GET /me/journal + Room).
 * STUB din WP-00b; implementarea în WP-C2.
 */
@Composable
fun JournalScreen(nav: NavController) {
    StubScreen(title = "Jurnal", owner = "WP-C2")
}
