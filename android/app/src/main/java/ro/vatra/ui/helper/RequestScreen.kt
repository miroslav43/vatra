package ro.vatra.ui.helper

import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.Avatar
import ro.vatra.core.model.Urgency
import ro.vatra.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.Session
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.SignalType
import ro.vatra.core.net.Net
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.helpHeadline
import ro.vatra.ui.theme.incidentStateText
import ro.vatra.ui.theme.openDialer
import ro.vatra.ui.theme.uiCall
import ro.vatra.ui.theme.urgencyText

private const val TAG = "VatraRequest"
private const val HTTP_FORBIDDEN = 403
private const val HTTP_CONFLICT = 409

/**
 * O cerere de ajutor (`GET /incidents/{id}`, reîmprospătată la 3 s cât ecranul e deschis).
 * „Sun-o acum” / „Sună-l acum” = `accept` (în paralel) + ACTION_DIAL cu numărul salvat local; dacă numărul lipsește,
 * un dialog îl cere și îl salvează doar pe telefon. „E în siguranță” = `close`, apoi înapoi.
 */
@Composable
fun RequestScreen(nav: NavController, incidentId: String) {
    // Toată starea ține de incident: dacă aceeași intrare din stivă primește alt id (launchSingleTop),
    // ecranul pornește de la zero, ca să nu sune sau să închidă cererea altcuiva.
    key(incidentId) { RequestScreenContent(nav, incidentId) }
}

@Composable
private fun RequestScreenContent(nav: NavController, incidentId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var incident by remember { mutableStateOf<IncidentOut?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var subject by remember { mutableStateOf<PersonRef?>(null) }
    var askPhoneFor by remember { mutableStateOf<PersonRef?>(null) }

    PollWhileVisible(key = incidentId, enabled = incident?.state != IncidentState.CLOSED) {
        when (val result = uiCall(TAG, "incidentul") { Net.api().incident(incidentId) }) {
            is UiResult.Ok -> {
                incident = result.value
                loadError = null
            }
            is UiResult.Error -> loadError = if (result.httpCode == HTTP_FORBIDDEN) {
                "Nu mai ai acces la această cerere."
            } else {
                result.message
            }
        }
    }
    val subjectName = incident?.subjectName
    LaunchedEffect(subjectName) {
        if (subjectName != null && subject == null) {
            subject = resolveSubject(incidentId, subjectName, incident?.subjectId)
        }
    }

    val dial: (String) -> Unit = { phone -> actionError = if (openDialer(context, phone)) null else NO_DIALER_MESSAGE }

    val call: () -> Unit = {
        val current = incident
        if (current != null) {
            if (current.state == IncidentState.HELP_REQUESTED) {
                acceptInBackground(scope, current) { result -> incident = result.first; actionError = result.second }
            }
            scope.launch {
                val person = subject ?: resolveSubject(incidentId, current.subjectName, current.subjectId).also { subject = it }
                val phone = person?.let { Session.phone(it.id) }
                when {
                    phone != null -> dial(phone)
                    person != null -> askPhoneFor = person
                    else -> actionError = "Nu știu pe cine să sun. Verifică internetul și încearcă din nou."
                }
            }
        }
    }
    RequestContent(
        incident = incident,
        loadError = loadError,
        actionError = actionError,
        onCall = call,
        onSafe = {
            scope.launch {
                when (val result = uiCall(TAG, "închiderea cererii") { Net.api().closeIncident(incidentId) }) {
                    is UiResult.Ok -> nav.popBackStack()
                    is UiResult.Error -> actionError = result.message
                }
            }
        },
        onBack = { nav.popBackStack() },
    )

    askPhoneFor?.let { person ->
        PhoneDialog(
            personName = person.displayName,
            memberId = person.id,
            onDismiss = { askPhoneFor = null },
            onSaved = { phone ->
                askPhoneFor = null
                dial(phone)
            },
        )
    }
}

@Composable
internal fun RequestContent(
    incident: IncidentOut?,
    loadError: String?,
    actionError: String?,
    onCall: () -> Unit,
    onSafe: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = null, onBack = onBack) {
        loadError?.let { MessageBox(it, MessageKind.ERROR) }
        if (incident == null) {
            if (loadError == null) LoadingBlock()
            return@VatraScreen
        }
        IncidentSummary(incident)
        actionError?.let { MessageBox(it, MessageKind.ERROR) }
        if (incident.state == IncidentState.CLOSED) return@VatraScreen
        BigButton(text = RomanianNames.callNow(incident.subjectName), icon = R.drawable.ic_call_fill, onClick = onCall)
        SecondaryButton(text = "E în siguranță", icon = R.drawable.ic_check_circle, onClick = onSafe)
    }
}

@Composable
private fun IncidentSummary(incident: IncidentOut) {
    val kind = if (incident.situation == null) SignalType.HELP_NOW else SignalType.HELP_REQUEST
    val closed = incident.state == IncidentState.CLOSED
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Avatar(incident.subjectName, incident.subjectId ?: incident.subjectName, size = 88.dp)
        Text(
            helpHeadline(incident.subjectName, kind, incident.situation),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!closed) {
                urgencyText(incident.urgency)?.let { text ->
                    val high = incident.urgency == Urgency.HIGH
                    StatusPill(
                        text,
                        color = if (high) VatraColors.Danger else VatraColors.Attention,
                        container = if (high) VatraColors.DangerContainer else VatraColors.EmberContainer,
                        icon = R.drawable.ic_warning,
                    )
                }
            }
            val helper = incident.helperName
            val state = incidentStateText(incident.state)
            val line = if (incident.state == IncidentState.ACCEPTED && helper != null) "$state de $helper" else state
            line?.let { StatusPill(it, color = VatraColors.InkSecondary, container = VatraColors.Paper) }
        }
        Text(
            "Vatra nu trimite conversația sau mesajul, doar situația.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** `accept` fără să întârzie apelul. Întoarce incidentul actualizat și, eventual, mesajul de eroare. */
private fun acceptInBackground(
    scope: CoroutineScope,
    incident: IncidentOut,
    onResult: (Pair<IncidentOut, String?>) -> Unit,
) {
    scope.launch {
        when (val result = uiCall(TAG, "preluarea cererii") { Net.api().acceptIncident(incident.incidentId) }) {
            is UiResult.Ok -> onResult(incident.copy(state = result.value.state) to null)
            is UiResult.Error -> {
                val message = when (result.httpCode) {
                    HTTP_CONFLICT -> "Altcineva a preluat deja cererea."
                    HTTP_FORBIDDEN -> "Nu mai ai acces la această cerere."
                    else -> "Nu am putut anunța că ai preluat cererea: ${result.message}"
                }
                onResult(incident to message)
            }
        }
    }
}
