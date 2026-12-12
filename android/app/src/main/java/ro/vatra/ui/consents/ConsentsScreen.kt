package ro.vatra.ui.consents

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * Consimțămintele: comutatorul auto_send și „Oprește” pentru fiecare destinatar (GET/PUT /me/consents).
 * STUB din WP-00b; implementarea în WP-C2.
 */
@Composable
fun ConsentsScreen(nav: NavController) {
    StubScreen(title = "Ce trimit familiei", owner = "WP-C2")
}
