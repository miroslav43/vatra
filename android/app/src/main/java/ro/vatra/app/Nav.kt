package ro.vatra.app

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import ro.vatra.BuildConfig
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import ro.vatra.app.onboarding.OnboardingScreen
import ro.vatra.core.Session
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.VatraMotion
import ro.vatra.ui.availability.AvailabilityScreen
import ro.vatra.ui.check.CheckMessageScreen
import ro.vatra.ui.consents.ConsentsScreen
import ro.vatra.ui.dns.FamilyDnsScreen
import ro.vatra.ui.elder.ElderHomeScreen
import ro.vatra.ui.elder.HelpNowScreen
import ro.vatra.ui.family.FamilyScreen
import ro.vatra.ui.family.HelpersScreen
import ro.vatra.ui.helper.HelperInboxScreen
import ro.vatra.ui.helper.RequestScreen
import ro.vatra.ui.journal.JournalScreen
import ro.vatra.ui.kids.KidScreen
import ro.vatra.ui.kids.KidsScreen
import ro.vatra.ui.minor.BlockScreen
import ro.vatra.ui.minor.KidAboutScreen
import ro.vatra.ui.minor.MinorHomeScreen
import ro.vatra.ui.plans.PlansScreen
import ro.vatra.ui.plans.ProposePlanView
import ro.vatra.ui.settings.AccountScreen
import ro.vatra.ui.settings.SettingsScreen

/**
 * TOATE rutele aplicației. Numele constantelor sunt chiar șirurile rutelor.
 * Pentru rutele cu argumente folosiți funcțiile: `nav.navigate(Routes.request(id))`,
 * `nav.navigate(Routes.block(domain, category.wire))`.
 */
@Suppress("ConstPropertyName")
object Routes {
    const val rolePicker = "rolePicker"
    const val onboarding = "onboarding"
    const val elderHome = "elderHome"
    const val helpNow = "helpNow"
    const val helperInbox = "helperInbox"
    const val request = "request/{incidentId}"
    const val minorHome = "minorHome"
    const val block = "block/{domain}/{category}"
    const val journal = "journal"
    const val consents = "consents"
    const val family = "family"
    const val helpers = "helpers"
    const val plans = "plans"
    const val familyDns = "familyDns"
    const val availability = "availability"
    const val kids = "kids"

    /** Din notificare: dacă un singur copil are ceva de văzut, se deschide direct el. */
    const val kidsNow = "kidsNow"
    const val kid = "kid/{kidId}"
    const val kidAbout = "kidAbout"
    const val settings = "settings"

    /** „Contul meu”: parola, codul de recuperare, dispozitivele, ieșirea din cont. */
    const val account = "account"
    const val check = "check"
    const val proposePlan = "proposePlan"

    const val ARG_INCIDENT_ID = "incidentId"
    const val ARG_DOMAIN = "domain"
    const val ARG_CATEGORY = "category"
    const val ARG_KID_ID = "kidId"

    fun request(incidentId: String): String = "request/${Uri.encode(incidentId)}"

    /** Un copil din „Copiii mei” (doar pentru tutorii lui; verificarea o face serverul). */
    fun kid(kidId: String): String = "kid/${Uri.encode(kidId)}"

    /** @param category valoarea din JSON a categoriei (Category.wire), ex. "gambling". */
    fun block(domain: String, category: String): String = "block/${Uri.encode(domain)}/${Uri.encode(category)}"

    /** Ecranul de start al unui rol: bunica → elderHome, minorul → minorHome, adultul → helperInbox. */
    fun startFor(role: Role): String = when (role) {
        Role.ELDER -> elderHome
        Role.MINOR -> minorHome
        Role.ADULT -> helperInbox
    }
}

/** Cât urcă ecranul nou la intrare, în pixeli: o mișcare mică, nu o glisare peste tot ecranul. */
private const val ENTER_RISE_PX = 24

/** Graful de navigare. `startDestination` îl decide MainActivity din Session. */
@Composable
fun VatraNavHost(nav: NavHostController, startDestination: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    NavHost(
        navController = nav,
        startDestination = startDestination,
        modifier = modifier,
        // Intrare: apare și urcă puțin (200 ms, ease-out); ieșire: dispare (150 ms, ease-in).
        // Cu „Elimină animațiile” din Android, Compose sare peste ele.
        enterTransition = {
            fadeIn(tween(VatraMotion.Enter, easing = VatraMotion.EaseOut)) +
                slideInVertically(tween(VatraMotion.Enter, easing = VatraMotion.EaseOut)) { ENTER_RISE_PX }
        },
        exitTransition = { fadeOut(tween(VatraMotion.Exit, easing = VatraMotion.EaseIn)) },
    ) {
        composable(Routes.rolePicker) { RolePickerScreen(nav) }
        composable(Routes.onboarding) {
            // Apăsare lungă pe logo → rolePicker, doar în debug: ecranele se pot vedea fără server.
            val devEntry: (() -> Unit)? = if (BuildConfig.DEBUG) ({ nav.navigate(Routes.rolePicker) }) else null
            OnboardingScreen(onDevEntry = devEntry, onDone = {
                scope.launch {
                    val role = Session.member()?.role
                    val target = if (role != null) Routes.startFor(role) else Routes.onboarding
                    nav.navigate(target) { popUpTo(nav.graph.id) { inclusive = true } }
                }
            })
        }
        composable(Routes.elderHome) { ElderHomeScreen(nav) }
        composable(Routes.helpNow) { HelpNowScreen(nav) }
        composable(Routes.helperInbox) { HelperInboxScreen(nav) }
        composable(
            Routes.request,
            arguments = listOf(navArgument(Routes.ARG_INCIDENT_ID) { type = NavType.StringType }),
        ) { entry ->
            RequestScreen(nav, entry.arguments?.getString(Routes.ARG_INCIDENT_ID).orEmpty())
        }
        composable(Routes.minorHome) { MinorHomeScreen(nav) }
        composable(
            Routes.block,
            arguments = listOf(
                navArgument(Routes.ARG_DOMAIN) { type = NavType.StringType },
                navArgument(Routes.ARG_CATEGORY) { type = NavType.StringType },
            ),
        ) { entry ->
            BlockScreen(
                nav,
                domain = entry.arguments?.getString(Routes.ARG_DOMAIN).orEmpty(),
                category = entry.arguments?.getString(Routes.ARG_CATEGORY).orEmpty(),
            )
        }
        composable(Routes.journal) { JournalScreen(nav) }
        composable(Routes.consents) { ConsentsScreen(nav) }
        composable(Routes.family) { FamilyScreen(nav) }
        composable(Routes.helpers) { HelpersScreen(nav) }
        composable(Routes.plans) { PlansScreen(nav) }
        composable(Routes.familyDns) { FamilyDnsScreen(nav) }
        composable(Routes.availability) { AvailabilityScreen(nav) }
        composable(Routes.kids) { KidsScreen(nav) }
        composable(Routes.kidsNow) { KidsScreen(nav, openSingle = true) }
        composable(
            Routes.kid,
            arguments = listOf(navArgument(Routes.ARG_KID_ID) { type = NavType.StringType }),
        ) { entry ->
            KidScreen(nav, entry.arguments?.getString(Routes.ARG_KID_ID).orEmpty())
        }
        composable(Routes.kidAbout) { KidAboutScreen(nav) }
        composable(Routes.settings) { SettingsScreen(nav) }
        composable(Routes.account) { AccountScreen(nav) }
        composable(Routes.check) { CheckMessageScreen(nav) }
        composable(Routes.proposePlan) {
            ProposePlanView(
                // Planul trimis se vede în listă, la „Propuse de mine”.
                onSent = { nav.navigate(Routes.plans) { popUpTo(Routes.proposePlan) { inclusive = true } } },
                onCancel = { nav.popBackStack() },
            )
        }
    }
}
