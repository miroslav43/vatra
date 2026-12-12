package ro.vatra.ui.elder

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * „Ajutor acum” (F4): contactele de încredere imediat, cu ACTION_DIAL, apoi HelpQueue.enqueue(HELP_NOW)
 * și starea cererii. STUB din WP-00b; implementarea în WP-C1.
 */
@Composable
fun HelpNowScreen(nav: NavController) {
    StubScreen(title = "Ajutor acum", owner = "WP-C1")
}
