package ro.vatra.ui.availability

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
import ro.vatra.core.model.AvailabilityOut
import ro.vatra.core.model.AvailabilityUpdate
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.uiCall
import java.time.LocalTime

private const val TAG = "VatraAvailability"
private const val HTTP_UNPROCESSABLE = 422

/** Ce se editează pe ecran; o copie nouă la fiecare schimbare. */
private data class AvailabilityForm(
    val zone: String,
    val quiet: Boolean = false,
    val from: LocalTime = DEFAULT_QUIET_FROM,
    val to: LocalTime = DEFAULT_QUIET_TO,
)

private enum class QuietEnd { FROM, TO }

/**
 * „Când pot fi anunțat” (`GET`/`PUT /me/availability`), din meniul fiecărui rol: fusul orar (implicit
 * al telefonului) și orele de liniște. În orele de liniște cererile de ajutor ajung întâi la ceilalți
 * oameni de sprijin, iar notificarea „O protecție s-a oprit” așteaptă dimineața; „Ajutor acum” vine oricând.
 */
@Composable
fun AvailabilityScreen(nav: NavController) {
    val scope = rememberCoroutineScope()
    val phoneZone = remember { phoneZoneId() }
    var saved by remember { mutableStateOf<AvailabilityOut?>(null) }
    var form by remember { mutableStateOf<AvailabilityForm?>(null) }
    var picking by remember { mutableStateOf<QuietEnd?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        when (val result = uiCall(TAG, "disponibilitatea") { Net.api().availability() }) {
            is UiResult.Ok -> {
                saved = result.value
                form = formOf(result.value, phoneZone)
            }
            is UiResult.Error -> {
                error = result.message
                form = AvailabilityForm(zone = phoneZone)
            }
        }
    }
    val change: (AvailabilityForm) -> Unit = { next -> form = next; notice = null }
    val save: (AvailabilityForm) -> Unit = { current ->
        scope.launch {
            saving = true
            when (val result = saveForm(current)) {
                is UiResult.Ok -> {
                    saved = result.value
                    form = formOf(result.value, phoneZone)
                    error = null
                    notice = "Am salvat."
                }
                is UiResult.Error -> error = result.message
            }
            saving = false
        }
    }

    VatraScreen(title = "Când pot fi anunțat", onBack = { nav.popBackStack() }) {
        Text(
            "În orele de liniște, cererile de ajutor ajung întâi la ceilalți oameni de sprijin, dacă pot " +
                "răspunde. „Ajutor acum” te anunță oricând.",
            style = MaterialTheme.typography.bodyLarge,
        )
        saved?.let { statusText(it)?.let { text -> Text(text, style = MaterialTheme.typography.titleMedium) } }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        notice?.let { MessageBox(it, MessageKind.SUCCESS) }
        val current = form
        if (current == null) {
            LoadingBlock()
            return@VatraScreen
        }
        Text("Fusul orar", style = MaterialTheme.typography.titleLarge)
        ZonePicker(zoneOptions(phoneZone, saved?.takeIf { it.configured }?.timeZone), current.zone, enabled = !saving) { zone ->
            change(current.copy(zone = zone))
        }
        QuietSwitch(checked = current.quiet, enabled = !saving) { quiet -> change(current.copy(quiet = quiet)) }
        if (current.quiet) {
            SecondaryButton(text = "De la ${clockText(current.from)}", onClick = { picking = QuietEnd.FROM }, enabled = !saving)
            SecondaryButton(text = "Până la ${clockText(current.to)}", onClick = { picking = QuietEnd.TO }, enabled = !saving)
            if (current.from == current.to) MessageBox("Alege două ore diferite.", MessageKind.ERROR)
        }
        if (saving) LoadingBlock("Salvez…") else BigButton(text = "Salvează", onClick = { save(current) })
        Text(
            "Cei pe care îi ajuți văd doar ora ta de acum și dacă e liniște la tine, nu și orele pe care le-ai ales.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    val current = form
    picking?.let { end ->
        if (current == null) return@let
        QuietTimeDialog(
            title = if (end == QuietEnd.FROM) "Liniște de la" else "Liniște până la",
            initial = if (end == QuietEnd.FROM) current.from else current.to,
            onConfirm = { time ->
                change(if (end == QuietEnd.FROM) current.copy(from = time) else current.copy(to = time))
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

private fun formOf(out: AvailabilityOut, phoneZone: String): AvailabilityForm {
    val from = parseClock(out.quietFrom)
    val to = parseClock(out.quietTo)
    return AvailabilityForm(
        zone = if (out.configured) out.timeZone else phoneZone,
        quiet = from != null && to != null,
        from = from ?: DEFAULT_QUIET_FROM,
        to = to ?: DEFAULT_QUIET_TO,
    )
}

private suspend fun saveForm(form: AvailabilityForm): UiResult<AvailabilityOut> {
    if (form.quiet && form.from == form.to) return UiResult.Error("Alege două ore diferite.")
    // corpul se construiește în uiCall: o valoare greșită (IllegalArgumentException) devine mesaj
    val result = uiCall(TAG, "salvarea disponibilității") { Net.api().setAvailability(bodyOf(form)) }
    return if (result is UiResult.Error && result.httpCode == HTTP_UNPROCESSABLE) {
        UiResult.Error("Nu am putut salva: fusul orar sau orele nu sunt bune. Alege din listă.", result.httpCode)
    } else {
        result
    }
}

private fun bodyOf(form: AvailabilityForm): AvailabilityUpdate = if (form.quiet) {
    AvailabilityUpdate(timeZone = form.zone, quietFrom = clockText(form.from), quietTo = clockText(form.to))
} else {
    AvailabilityUpdate(timeZone = form.zone)
}

private fun statusText(out: AvailabilityOut): String? {
    val time = out.localTime ?: return null
    return if (out.quietNow) "Acum la tine e $time: ești în orele de liniște." else "Acum la tine e $time."
}
