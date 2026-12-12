package ro.vatra.ui.consents

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.ConsentUpdate
import ro.vatra.core.net.Net
import ro.vatra.ui.minor.rememberKidZone
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.Expandable
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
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

    ConsentsContent(
        consents = consents,
        error = error,
        busyId = busyId,
        hasKidZone = kidZone != null,
        onBack = { nav.popBackStack() },
        onAutoSend = { consent, value -> update(ConsentUpdate(grantId = consent.id, autoSend = value)) },
        onStop = { consent -> confirmStop = consent },
        onOpen = { route -> nav.navigate(route) },
        onDeviceCheck = { OnDeviceCheckCard() },
    )

    confirmStop?.let { consent ->
        ConfirmDialog(
            title = "Oprești acest semnal?",
            text = "${signalTypeLabel(consent.signalType)} nu va mai pleca spre ${consent.recipientName}.",
            confirm = "Oprește",
            onConfirm = { update(ConsentUpdate(grantId = consent.id, revoked = true)) },
            onDismiss = { confirmStop = null },
            destructive = true,
        )
    }
}

@Composable
fun ConsentsContent(
    consents: List<ConsentOut>?,
    error: String?,
    busyId: String?,
    hasKidZone: Boolean,
    onBack: () -> Unit,
    onAutoSend: (ConsentOut, Boolean) -> Unit,
    onStop: (ConsentOut) -> Unit,
    onOpen: (String) -> Unit,
    onDeviceCheck: @Composable () -> Unit,
) {
    VatraScreen(title = "Ce se trimite despre mine", onBack = onBack) {
        Text(
            "Tu alegi ce semnale pleacă despre tine. " +
                if (hasKidZone) "Semnalele nu au niciodată conținut." else "Conținutul nu pleacă niciodată.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (hasKidZone) {
            MessageBox("Separat de semnale, tutorele tău a pornit zona copilului. Ce vede el scrie în „Ce știe Vatra despre mine”.")
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        SectionTitle("Ce pleacă și către cine")
        when {
            consents == null -> if (error == null) LoadingBlock()
            consents.isEmpty() -> GroupedList {
                ListRow(
                    title = "Niciun semnal pornit",
                    detail = "Cererile de ajutor le permiți din „Oamenii mei de sprijin”.",
                    leading = { IconTile(R.drawable.ic_lock, VatraColors.Safe) },
                )
            }
            else -> consents.forEach { consent ->
                ConsentCard(
                    consent = consent,
                    busy = busyId == consent.id,
                    onAutoSendChange = { value -> onAutoSend(consent, value) },
                    onStop = { onStop(consent) },
                )
            }
        }
        SectionNote("„Ajutor acum” ajunge mereu la toți oamenii tăi de sprijin.")
        SignalFieldsExplanation()
        SectionTitle("Pe acest telefon")
        onDeviceCheck()
        GroupedList {
            MenuRow(
                "Jurnal",
                R.drawable.ic_history,
                { onOpen(Routes.journal) },
                detail = "Tot ce a plecat despre tine",
                tint = VatraColors.InkSecondary,
            )
            RowDivider()
            MenuRow("Oamenii mei de sprijin", R.drawable.ic_favorite, { onOpen(Routes.helpers) }, tint = VatraColors.Danger)
        }
    }
}

/**
 * Ce câmpuri are fiecare semnal (SIGNAL_FIELDS): doar valori dintr-o listă fixă și numere,
 * niciodată conținut. Pe lângă ele, fiecare semnal are un cod, codul tău și ora.
 */
@Composable
private fun SignalFieldsExplanation() {
    Expandable("Ce conține fiecare semnal") {
        Bullets(
            listOf(
                "Cerere de ajutor: situația dintr-o listă (de exemplu „posibilă fraudă bancară”) și urgența.",
                "Ajutor acum: doar că ai apăsat butonul.",
                "Propunere „hai să vorbim”: doar propunerea, pleacă numai când apeși tu.",
                "Rezumat săptămânal: perioada în zile, câte mesaje ai verificat, câte avertizări și câte cereri de " +
                    "ajutor. Doar numere.",
            ),
        )
        SecondaryText("Toate au și un cod, codul tău și ora. Mesajele, numele celor care te sună și conversațiile nu pleacă niciodată.")
    }
}
