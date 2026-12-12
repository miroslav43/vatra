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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.vatra.core.connection.AllGoodWorker
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.core.model.Role
import ro.vatra.core.push.KidPush
import ro.vatra.core.push.PushRegistration
import ro.vatra.core.push.VatraMessagingService
import ro.vatra.core.queue.HelpQueue
import ro.vatra.ui.kids.KidsAvailability
import ro.vatra.ui.theme.VatraTheme

/**
 * Extra-ul String cu ruta deschisă după pornire (convenție între benzi): notificările de ajutor
 * (helperInbox), cele ale zonei copilului (kidsNow), ale familiei (family) și notificarea de blocare a scutului (Routes.block(...)). Folosiți
 * [MainActivity.intentFor]. Rutele permise sunt filtrate: o aplicație străină nu poate deschide
 * „Ajutor acum” (care trimite o cerere) sau onboarding-ul.
 */
const val EXTRA_ROUTE = "ro.vatra.route"

private const val TAG = "VatraMain"

/**
 * Singura activitate pentru cele trei roluri. Pornire:
 *  - fără token → onboarding („Am cont”, codul de invitație sau o familie nouă); RolePicker rămâne doar
 *    intrare de dezvoltare;
 *  - cu token, dar cu contul rămas de făcut la mijloc → tot onboarding, la pasul de cont;
 *  - cu token → ecranul rolului din Session.member().role;
 *  - dacă tokenul dispare cât aplicația e deschisă (401, ieșire din cont), înapoi la onboarding;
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
            VatraRoot(routeState, onRouteHandled = { pendingRoute.value = null })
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
    var role by rememberSaveable { mutableStateOf(Role.ADULT) }
    LaunchedEffect(Unit) {
        if (start == null) {
            role = readRole() ?: Role.ADULT
            start = resolveStartDestination()
        }
    }

    val destination = start
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val currentRoute = entry?.destination?.route
    // Rolul dă mărimea textului și accentul: se schimbă după onboarding sau (în debug) din rolePicker.
    LaunchedEffect(currentRoute) { role = roleOn(currentRoute) ?: role }

    VatraTheme(role) {
        Surface(modifier = Modifier.fillMaxSize()) {
            if (destination == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                VatraShell(nav, role, currentRoute, destination)
            }
        }
    }
    if (destination == null) return

    SessionLostWatch(nav)
    val route by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(route) {
        val target = route ?: return@LaunchedEffect
        val devEntry = BuildConfig.DEBUG && target == Routes.rolePicker
        if (devEntry || !readTokenOrNull().isNullOrBlank()) navigateExternal(nav, target)
        onRouteHandled()
    }
}

/**
 * Cât aplicația e deschisă: dacă tokenul dispare (serverul a scos telefonul, sau omul a ieșit din cont), duce la
 * onboarding și golește stiva. Nu navighează de două ori: dacă suntem deja acolo, nu face nimic.
 */
@Composable
private fun SessionLostWatch(nav: NavHostController) {
    LaunchedEffect(Unit) {
        var hadToken = !readTokenOrNull().isNullOrBlank()
        Session.tokenFlow.collect { token ->
            val hasToken = !token.isNullOrBlank()
            val route = nav.currentDestination?.route
            if (hadToken && !hasToken && route != null && route != Routes.onboarding) {
                nav.navigate(Routes.onboarding) { popUpTo(nav.graph.id) { inclusive = true } }
            }
            hadToken = hasToken
        }
    }
}

/** Ecranul curent și, dacă e o filă, meniul de jos. Cu tastatura deschisă, meniul se ascunde. */
@Composable
private fun VatraShell(nav: NavHostController, role: Role, currentRoute: String?, startDestination: String) {
    val kidsAvailable by KidsAvailability.available.collectAsStateWithLifecycle()
    val tabs = remember(role, kidsAvailable) { tabsFor(role, kidsAvailable == true) }
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val showBar = !keyboardOpen && tabs.any { it.route == currentRoute }
    val sides = if (showBar) WindowInsetsSides.Top + WindowInsetsSides.Horizontal else WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom

    CompositionLocalProvider(LocalTabRoutes provides tabs.map { it.route }.toSet()) {
        Column(modifier = Modifier.fillMaxSize()) {
            VatraNavHost(
                nav = nav,
                startDestination = startDestination,
                modifier = Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(sides)),
            )
            if (showBar) BottomBar(tabs, currentRoute, onSelect = { tab -> openTab(nav, tabs, tab) })
        }
    }
}

/** Rolul pentru ruta curentă; null = rămâne cel de dinainte (de exemplu, în onboarding). */
private suspend fun roleOn(route: String?): Role? = when (route) {
    null, Routes.onboarding, Routes.rolePicker -> null
    Routes.elderHome -> Role.ELDER
    Routes.minorHome -> Role.MINOR
    else -> readRole()
}

private suspend fun readRole(): Role? = if (readTokenOrNull().isNullOrBlank()) null else Session.member()?.role

private suspend fun resolveStartDestination(): String {
    val token = readTokenOrNull()
    if (token.isNullOrBlank()) return Routes.onboarding
    val role = Session.member()?.role ?: return Routes.onboarding
    // A intrat cu un cod și aplicația s-a închis înainte să-și facă contul: pasul se reia.
    if (Session.accountPending()) return Routes.onboarding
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
    Routes.kidsNow,
    Routes.family,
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
    return when {
        KidPush.isKid(kind) -> Routes.kidsNow
        KidPush.isFamily(kind) -> Routes.family
        else -> Routes.helperInbox
    }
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
