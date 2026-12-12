package ro.vatra.ui.consents

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.app.Routes
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.ConsentUpdate
import ro.vatra.core.net.Net
import ro.vatra.ui.minor.rememberKidZone
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.signalTypeLabel
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraConsents"

/**
 * Consimțămintele (`GET` / `PUT /me/consents`): pentru fiecare tip de semnal și destinatar,
 * comutatorul „Trimite automat la risc mare” (auto_send) și „Oprește” (revoked=true, cu confirmare).
 * Dedesubt, „Verific mesajele doar pe telefon” ([OnDeviceCheckCard]), o setare doar a telefonului.
 */
@Composable
fun ConsentsScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    var consents by remember { mutableStateOf<List<ConsentOut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var confirmStop by remember { mutableStateOf<ConsentOut?>(null) }
    val kidZone = rememberKidZone()  // doar pe telefonul unui copil cu zona pornită

    LaunchedEffect(Unit) {
        when (val result = uiCall(TAG, "consimțămintele") { Net.api().consents() }) {
            is UiResult.Ok -> consents = result.value
            is UiResult.Error -> error = result.message
        }
    }

    val update: (ConsentUpdate) -> Unit = { body ->
        scope.launch {
            busyId = body.grantId
            when (val result = uiCall(TAG, "schimbarea consimțământului") { Net.api().updateConsent(body) }) {
                is UiResult.Ok -> {
                    consents = consents?.map { if (it.id == result.value.id) result.value else it }
                    error = null
                }
                is UiResult.Error -> error = result.message
            }
            busyId = null
        }
    }

    VatraScreen(title = "Ce se trimite despre mine", onBack = { nav.popBackStack() }) {
        Text(
            "Tu alegi ce semnale pleacă despre tine. " +
                if (kidZone == null) "Conținutul nu pleacă niciodată." else "Semnalele nu au niciodată conținut.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (kidZone != null) {
            MessageBox(
                "Separat de semnale, tutorele tău a pornit zona copilului. Ce vede el scrie în „Ce știe Vatra despre mine”.",
            )
        }
        Text(
            "„Ajutor acum” ajunge mereu la toți oamenii tăi de sprijin.",
            style = MaterialTheme.typography.bodyMedium,
        )
        SignalFieldsExplanation()
        error?.let { MessageBox(it, MessageKind.ERROR) }
        val list = consents
        when {
            list == null -> if (error == null) LoadingBlock()
            list.isEmpty() -> Text(
                "Nu pleacă niciun alt semnal despre tine. Cererile de ajutor le permiți din „Oamenii mei de sprijin”.",
                style = MaterialTheme.typography.bodyLarge,
            )
            else -> list.forEach { consent ->
                ConsentCard(
                    consent = consent,
                    busy = busyId == consent.id,
                    onAutoSendChange = { value -> update(ConsentUpdate(grantId = consent.id, autoSend = value)) },
                    onStop = { confirmStop = consent },
                )
            }
        }
        OnDeviceCheckCard()
        SmallLink("Oamenii mei de sprijin", onClick = { nav.navigate(Routes.helpers) })
        SmallLink("Jurnal: ce a plecat despre mine", onClick = { nav.navigate(Routes.journal) })
    }

    confirmStop?.let { consent ->
        AlertDialog(
            onDismissRequest = { confirmStop = null },
            title = { Text("Oprești acest semnal?") },
            text = {
                Text("${signalTypeLabel(consent.signalType)} nu va mai pleca spre ${consent.recipientName}.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = null
                    update(ConsentUpdate(grantId = consent.id, revoked = true))
                }) { Text("Oprește") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = null }) { Text("Renunț") } },
        )
    }
}

/**
 * Ce câmpuri are fiecare semnal (SIGNAL_FIELDS): doar valori dintr-o listă fixă și numere,
 * niciodată conținut. Pe lângă ele, fiecare semnal are un cod, codul tău și ora.
 */
@Composable
private fun SignalFieldsExplanation() {
    InfoCard {
        Text("Ce conține fiecare semnal", style = MaterialTheme.typography.titleMedium)
        Text(
            "• Cerere de ajutor: situația dintr-o listă (de exemplu „posibilă fraudă bancară”) și urgența.\n" +
                "• Ajutor acum: doar că ai apăsat butonul.\n" +
                "• Propunere „hai să vorbim”: doar propunerea, pleacă numai când apeși tu.\n" +
                "• Rezumat săptămânal: perioada în zile, câte mesaje ai verificat, câte avertizări și " +
                "câte cereri de ajutor. Doar numere.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Toate au și un cod, codul tău și ora. Mesajele, numele celor care te sună și conversațiile nu pleacă niciodată.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
