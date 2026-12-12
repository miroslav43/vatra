package ro.vatra.app

import android.content.Context
import android.content.Intent
import android.database.SQLException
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.vatra.core.connection.AllGoodWorker
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.core.push.KidPush
import ro.vatra.core.push.PushRegistration
import ro.vatra.core.push.VatraMessagingService
import ro.vatra.core.queue.HelpQueue
import ro.vatra.ui.theme.VatraTheme

/**
 * Extra-ul String cu ruta deschisă după pornire (convenție între benzi): notificările de ajutor
 * (helperInbox), cele ale zonei copilului (kids) și notificarea de blocare a scutului (Routes.block(...)). Folosiți
 * [MainActivity.intentFor]. Rutele permise sunt filtrate: o aplicație străină nu poate deschide
 * „Ajutor acum” (care trimite o cerere) sau onboarding-ul.
 */
const val EXTRA_ROUTE = "ro.vatra.route"

private const val TAG = "VatraMain"

/**
 * Singura activitate pentru cele trei roluri. Pornire:
 *  - fără token → onboarding (codul de invitație); RolePicker rămâne doar intrare de dezvoltare;
 *  - cu token → ecranul rolului din Session.member().role;
 *  - apoi, dacă intent-ul are [EXTRA_ROUTE] (sau vine dintr-o notificare FCM), navighează acolo.
 */
class MainActivity : ComponentActivity() {

    private val pendingRoute = MutableStateFlow<String?>(null)
    private val routeState: StateFlow<String?> = pendingRoute.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // La recrearea activității (rotire), intent-ul e același: nu navigăm a doua oară.
        if (savedInstanceState == null) pendingRoute.value = routeFromIntent(intent)
        // NavHost citește intent-ul activității ca legătură de navigare (extra-urile
        // android-support-nav:controller:* și URI-ul de date) și ar ocoli filtrul de mai jos.
        // După ce am extras ruta validată, rămâne un intent curat.
        setIntent(cleanIntent())
        lifecycleScope.launch { resumeSessionWork() }
        setContent {
            VatraTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    VatraRoot(routeState, onRouteHandled = { pendingRoute.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFromIntent(intent)?.let { pendingRoute.value = it }
        setIntent(cleanIntent())
    }

    private fun cleanIntent(): Intent = Intent(this, MainActivity::class.java)

    /** Cu sesiune: reprogramează cererile rămase în coadă și reîmprospătează tokenul FCM la server. */
    private suspend fun resumeSessionWork() {
        val token = readTokenOrNull()
        if (token.isNullOrBlank()) return
        try {
            HelpQueue.resumePending(applicationContext)
        } catch (e: SQLException) {
            Log.e(TAG, "Coada locală nu poate fi citită (${e.javaClass.simpleName})")
        }
        PushRegistration.registerInBackground(applicationContext)
        AllGoodWorker.schedule(applicationContext)  // rezumatul săptămânal (pleacă doar cu acord ALL_GOOD)
    }

    companion object {
        /** Intent care deschide (sau aduce în față) aplicația pe [route]. Pentru PendingIntent-uri. */
        fun intentFor(context: Context, route: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
private fun VatraRoot(pendingRoute: StateFlow<String?>, onRouteHandled: () -> Unit) {
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (start == null) start = resolveStartDestination() }

    val destination = start
    if (destination == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val nav = rememberNavController()
    VatraNavHost(nav = nav, startDestination = destination, modifier = Modifier.fillMaxSize().safeDrawingPadding())

    val route by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(route) {
        val target = route ?: return@LaunchedEffect
        val devEntry = BuildConfig.DEBUG && target == Routes.rolePicker
        if (devEntry || !readTokenOrNull().isNullOrBlank()) navigateExternal(nav, target)
        onRouteHandled()
    }
}

private suspend fun resolveStartDestination(): String {
    val token = readTokenOrNull()
    if (token.isNullOrBlank()) return Routes.onboarding
    val role = Session.member()?.role ?: return Routes.onboarding
    return Routes.startFor(role)
}

private suspend fun readTokenOrNull(): String? = try {
    Session.token()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.e(TAG, "Sesiunea nu poate fi citită; pornesc cu codul de invitație (${e.javaClass.simpleName})")
    null
}

/** Dacă ruta e deja în stivă, revine la ea; altfel o deschide deasupra. */
private fun navigateExternal(nav: NavHostController, route: String) {
    val inBackStack = try {
        nav.getBackStackEntry(route)
        true
    } catch (e: IllegalArgumentException) {
        false
    }
    nav.navigate(route) {
        launchSingleTop = true
        if (inBackStack) popUpTo(route)
    }
}

private val EXTERNAL_ROUTES = setOf(
    Routes.helperInbox,
    Routes.elderHome,
    Routes.minorHome,
    Routes.journal,
    Routes.consents,
    Routes.kids,
)

/** Ruta cerută prin [EXTRA_ROUTE] sau, pentru o notificare FCM afișată de sistem, inbox-ul ori „Copiii mei”. */
private fun routeFromIntent(intent: Intent?): String? {
    if (intent == null) return null
    val requested = intent.getStringExtra(EXTRA_ROUTE)
    if (requested != null) {
        if (isAllowedExternalRoute(requested)) return requested
        Log.w(TAG, "Rută externă respinsă") // nu logăm ruta: poate conține un domeniu
        return null
    }
    val kind = intent.getStringExtra(VatraMessagingService.KEY_KIND) ?: return null
    return if (KidPush.isKid(kind)) Routes.kids else Routes.helperInbox
}

private fun isAllowedExternalRoute(route: String): Boolean {
    if (route in EXTERNAL_ROUTES) return true
    if (route == Routes.rolePicker) return BuildConfig.DEBUG
    val parts = route.split('/')
    return when (parts.first()) {
        "request" -> parts.size == 2 && parts[1].isNotBlank()
        "block" -> parts.size == 3 && parts[1].isNotBlank() && parts[2].isNotBlank()
        else -> false
    }
}
