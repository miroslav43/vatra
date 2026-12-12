package ro.vatra.app.onboarding

import android.Manifest
import android.util.Log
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ro.vatra.core.connection.AllGoodWorker
import ro.vatra.core.push.PushRegistration
import ro.vatra.ui.family.HelpersEditor
import ro.vatra.ui.family.InviteSection
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraOnboarding"

/**
 * Onboarding: „Am un cod de invitație” (`POST /invites/{code}/accept`) sau „Creez o familie nouă”
 * (`POST /families`, cel care creează e ADULT) → Session.save → permisiunea de notificări → tokenul
 * FCM (dacă Firebase e disponibil) → pașii rolului:
 *  - oamenii de sprijin (oricine îi are, în demo bunica): numărul fiecăruia, salvat doar local;
 *  - bunica (ELDER): „Pornește protecția la apeluri” (accesibilitate + filtrarea apelurilor);
 *  - cei sprijiniți (în demo Andrei și Ioana): numărul fiecărei persoane sprijinite;
 *  - cine tocmai a creat familia: „Invită-ți familia” (opțional);
 *  - cine intră într-o familie nouă: „Oamenii tăi de sprijin” (opțional).
 * Apoi `onDone`, iar Nav duce la ecranul rolului și golește stiva.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, onDevEntry: (() -> Unit)? = null) {
    val context = LocalContext.current
    var accepted by rememberSaveable { mutableStateOf(false) }
    var entry by rememberSaveable { mutableStateOf(ENTRY_CHOICE) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf<OnboardingPlan?>(null) }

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
            plan = OnboardingPlan.load()
        }
    }

    if (!accepted) {
        val onJoined: () -> Unit = {
            if (needsNotificationPermission(context)) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                PushRegistration.registerInBackground(context)
                accepted = true
            }
        }
        when (entry) {
            ENTRY_INVITE -> InviteCodeStep(onAccepted = onJoined, onBack = { entry = ENTRY_CHOICE })
            ENTRY_CREATE -> CreateFamilyStep(onCreated = onJoined, onBack = { entry = ENTRY_CHOICE })
            else -> WelcomeStep(onInvite = { entry = ENTRY_INVITE }, onCreate = { entry = ENTRY_CREATE }, onDevEntry = onDevEntry)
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
        OnboardingStep.INVITE_FAMILY -> VatraScreen(title = "Invită-ți familia") {
            Text(
                "Fă câte un cod pentru fiecare om din familie. Fiecare îl scrie o singură dată, pe telefonul lui.",
                style = MaterialTheme.typography.bodyLarge,
            )
            InviteSection(familyId = current.familyId.orEmpty(), startOpen = true)
            SecondaryButton(text = "Mai departe", onClick = next)
        }
        OnboardingStep.CHOOSE_HELPERS -> VatraScreen(title = "Oamenii tăi de sprijin") {
            Text("Tu alegi cine te ajută. Poți schimba oricând, din meniu.", style = MaterialTheme.typography.bodyLarge)
            HelpersEditor(onDone = next)
        }
    }
}

private const val ENTRY_CHOICE = "choice"
private const val ENTRY_INVITE = "invite"
private const val ENTRY_CREATE = "create"
