package ro.vatra.app.onboarding

import android.Manifest
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.connection.AllGoodWorker
import ro.vatra.core.model.Role
import ro.vatra.core.net.NetErrors
import ro.vatra.core.net.SessionGuard
import ro.vatra.core.push.PushRegistration
import ro.vatra.ui.family.HelpersEditor
import ro.vatra.ui.family.InviteSection
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraOnboarding"

/**
 * Onboarding. Trei drumuri de intrare:
 *  - „Am cont”: nume și parolă (`POST /account/login`), sau, dacă parola e uitată, codul de recuperare;
 *  - „Am un cod de invitație” (`POST /invites/{code}/accept`);
 *  - „Creez o familie nouă” (`POST /families`, cel care creează e ADULT).
 * După un cod sau după crearea familiei, adultul și bunica fac un cont (nume de utilizator, parolă, cod de
 * recuperare); pasul se reia la pornire dacă aplicația s-a închis la mijloc, și se sare la un server vechi.
 * Apoi: permisiunea de notificări → tokenul FCM (dacă Firebase e disponibil) → pașii rolului:
 *  - oamenii de sprijin (oricine îi are, în demo bunica): numărul fiecăruia, salvat doar local;
 *  - bunica (ELDER): „Pornește protecția la apeluri” (accesibilitate + filtrarea apelurilor);
 *  - cei sprijiniți (în demo Andrei și Ioana): numărul fiecărei persoane sprijinite;
 *  - cine tocmai a creat familia: „Ai copii?” și „Invită-ți familia” (opționale);
 *  - cine intră într-o familie nouă: „Oamenii tăi de sprijin” (la un copil, cu tutorii primii).
 * Apoi `onDone`, iar Nav duce la ecranul rolului și golește stiva.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, onDevEntry: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null: încă verific dacă a rămas un cont de făcut de la o pornire anterioară.
    var entry by rememberSaveable { mutableStateOf<String?>(null) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var created by rememberSaveable { mutableStateOf(false) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf<OnboardingPlan?>(null) }
    val lost by SessionGuard.lostNotice.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (entry == null) entry = if (Session.accountPending()) ENTRY_ACCOUNT else ENTRY_CHOICE
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        Log.i(TAG, "Permisiunea de notificări: ${if (granted) "acordată" else "refuzată"}")
        PushRegistration.registerInBackground(context)
        accepted = true
    }

    LaunchedEffect(accepted) {
        if (accepted) {
            AllGoodWorker.schedule(context)  // rezumatul săptămânal, fără să aștepte repornirea aplicației
            plan = OnboardingPlan.load(createdNow = created)
        }
    }

    if (!accepted) {
        val onJoined: () -> Unit = {
            SessionGuard.clearNotice()
            if (needsNotificationPermission(context)) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                PushRegistration.registerInBackground(context)
                accepted = true
            }
        }
        // După un cod sau o familie nouă, contul vine primul; la un copil, steagul nu e pus și se trece mai departe.
        val afterCode: () -> Unit = {
            scope.launch { if (Session.accountPending()) entry = ENTRY_ACCOUNT else onJoined() }
        }
        val lostNotice = if (lost) NetErrors.SESSION_LOST else null
        BackHandler(enabled = entry in ENTRY_FORMS) {
            entry = if (entry == ENTRY_RECOVER) ENTRY_LOGIN else ENTRY_CHOICE
        }
        when (entry) {
            null -> LoadingBlock()
            ENTRY_LOGIN -> LoginStep(
                onLoggedIn = onJoined,
                onForgot = { entry = ENTRY_RECOVER },
                onBack = { entry = ENTRY_CHOICE },
                notice = lostNotice,
            )
            ENTRY_RECOVER -> RecoverStep(onRecovered = { entry = ENTRY_NEW_CODE }, onBack = { entry = ENTRY_LOGIN })
            ENTRY_INVITE -> InviteCodeStep(onAccepted = afterCode, onBack = { entry = ENTRY_CHOICE })
            ENTRY_CREATE -> CreateFamilyStep(
                onCreated = {
                    created = true
                    afterCode()
                },
                onBack = { entry = ENTRY_CHOICE },
            )
            ENTRY_ACCOUNT -> AccountStep(onCreated = { entry = ENTRY_NEW_CODE }, onSkip = onJoined)
            ENTRY_NEW_CODE -> NewRecoveryCode(onDone = onJoined)
            else -> WelcomeStep(
                onLogin = { entry = ENTRY_LOGIN },
                onInvite = { entry = ENTRY_INVITE },
                onCreate = { entry = ENTRY_CREATE },
                notice = lostNotice,
                onDevEntry = onDevEntry,
            )
        }
        return
    }

    val current = plan
    if (current == null) {
        LoadingBlock()
        return
    }
    val step = current.steps.getOrNull(stepIndex)
    if (step == null) {
        LaunchedEffect(Unit) { onDone() }
        LoadingBlock("Gata. Deschid Vatra…")
        return
    }
    val next: () -> Unit = { stepIndex += 1 }
    when (step) {
        OnboardingStep.HELPER_PHONES -> PhoneNumbersStep(
            title = "Oamenii tăi de sprijin",
            explanation = "Scrie numărul de telefon al fiecăruia. Când apeși „Ajutor acum”, îi poți suna " +
                "imediat. Numerele rămân doar pe acest telefon.",
            people = current.helpers,
            onNext = next,
        )
        OnboardingStep.PROTECTION -> ProtectionSetup(onFinished = next)
        OnboardingStep.SUPPORTED_PHONES -> PhoneNumbersStep(
            title = "Pe cine ajuți",
            explanation = "Scrie numărul de telefon al fiecărei persoane pe care o ajuți. Când îți cere " +
                "ajutorul, o suni cu un singur buton. Numerele rămân doar pe acest telefon.",
            people = current.supported,
            onNext = next,
        )
        OnboardingStep.KIDS -> KidsAskStep(onNext = next)
        OnboardingStep.INVITE_FAMILY -> VatraScreen(title = "Invită-ți familia") {
            Text(
                "Fă câte un cod pentru fiecare adult sau bunic din familie. Fiecare îl scrie o singură dată, " +
                    "pe telefonul lui.",
                style = MaterialTheme.typography.bodyLarge,
            )
            InviteSection(familyId = current.familyId.orEmpty(), startOpen = true)
            SecondaryButton(text = "Mai departe", onClick = next)
        }
        OnboardingStep.CHOOSE_HELPERS -> VatraScreen(title = "Oamenii tăi de sprijin") {
            val minor = current.role == Role.MINOR
            Text(
                if (minor) {
                    "Alege pe cine anunțăm când ai nevoie de ajutor. Părinții tăi sunt primii în listă. " +
                        "Poți schimba oricând, din Setări."
                } else {
                    "Tu alegi cine te ajută. Poți schimba oricând, din meniu."
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            HelpersEditor(onDone = next, guardianNames = current.guardianNames, explicitSkip = minor)
        }
    }
}

/** Codul de recuperare de arătat (cont nou sau recuperare). Dacă s-a pierdut din memorie, se trece mai departe. */
@Composable
private fun NewRecoveryCode(onDone: () -> Unit) {
    val code = ShownRecoveryCode.value
    if (code == null) {
        LaunchedEffect(Unit) { onDone() }
        LoadingBlock()
    } else {
        RecoveryCodeStep(code = code, onDone = onDone)
    }
}

private const val ENTRY_CHOICE = "choice"
private const val ENTRY_LOGIN = "login"
private const val ENTRY_RECOVER = "recover"
private const val ENTRY_INVITE = "invite"
private const val ENTRY_CREATE = "create"
private const val ENTRY_ACCOUNT = "account"
private const val ENTRY_NEW_CODE = "newcode"

/** Ecranele din care „Înapoi” al telefonului duce la alegere, nu afară din aplicație. */
private val ENTRY_FORMS = setOf(ENTRY_LOGIN, ENTRY_RECOVER, ENTRY_INVITE, ENTRY_CREATE)
