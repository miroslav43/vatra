package ro.vatra.app.onboarding

import android.Manifest
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ro.vatra.core.push.PushRegistration
import ro.vatra.ui.theme.LoadingBlock

private const val TAG = "VatraOnboarding"

/**
 * Onboarding: codul de invitație → `POST /invites/{code}/accept` → Session.save → permisiunea de
 * notificări → tokenul FCM (dacă Firebase e disponibil) → pașii rolului:
 *  - oamenii de sprijin (oricine îi are, în demo bunica): numărul fiecăruia, salvat doar local;
 *  - bunica (ELDER): „Pornește protecția la apeluri” (accesibilitate + filtrarea apelurilor);
 *  - cei sprijiniți (în demo Andrei și Ioana): numărul fiecărei persoane sprijinite.
 * Apoi `onDone`, iar Nav duce la ecranul rolului și golește stiva.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var accepted by rememberSaveable { mutableStateOf(false) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf<OnboardingPlan?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        Log.i(TAG, "Permisiunea de notificări: ${if (granted) "acordată" else "refuzată"}")
        PushRegistration.registerInBackground(context)
        accepted = true
    }

    LaunchedEffect(accepted) { if (accepted) plan = OnboardingPlan.load() }

    if (!accepted) {
        InviteCodeStep(onAccepted = {
            if (needsNotificationPermission(context)) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                PushRegistration.registerInBackground(context)
                accepted = true
            }
        })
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
    }
}
