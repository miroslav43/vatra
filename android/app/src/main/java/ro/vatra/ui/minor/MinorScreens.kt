package ro.vatra.ui.minor

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import ro.vatra.ui.theme.StubScreen

/**
 * Ecranul minorului: pornirea scutului (ShieldController), starea lui, „Ajutor acum”.
 * STUB din WP-00b; implementarea în WP-C3.
 */
@Composable
fun MinorHomeScreen(nav: NavController) {
    StubScreen(title = "Scutul", owner = "WP-C3")
}

/**
 * Ecranul de blocare: categoria și „Cred că e o greșeală” (POST /shield/appeals).
 * @param category valoarea din JSON (Category.wire), ex. "gambling".
 * STUB din WP-00b; implementarea în WP-C3.
 */
@Composable
fun BlockScreen(nav: NavController, domain: String, category: String) {
    StubScreen(title = "Am blocat · $category", owner = "WP-C3")
}
