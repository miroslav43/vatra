package ro.vatra.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import ro.vatra.core.Session
import ro.vatra.ui.theme.VatraTheme

/**
 * Singura activitate pentru cele trei roluri. Pornire:
 *  - fără token → alegerea rolului (Routes.rolePicker; onboarding-ul real vine în WP-C1);
 *  - cu token → ecranul rolului din Session.member().role.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VatraTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    VatraRoot()
                }
            }
        }
    }
}

@Composable
private fun VatraRoot() {
    var start by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { start = resolveStartDestination() }

    val destination = start
    if (destination == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val nav = rememberNavController()
    VatraNavHost(nav = nav, startDestination = destination, modifier = Modifier.fillMaxSize().safeDrawingPadding())
}

private suspend fun resolveStartDestination(): String {
    val token = try {
        Session.token()
    } catch (e: Exception) {
        Log.e("VatraMain", "Sesiunea nu poate fi citită; pornesc cu alegerea rolului", e)
        null
    }
    if (token == null) return Routes.rolePicker
    val role = Session.member()?.role ?: return Routes.rolePicker
    return Routes.startFor(role)
}
