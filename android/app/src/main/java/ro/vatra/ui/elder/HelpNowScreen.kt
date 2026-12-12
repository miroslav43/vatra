package ro.vatra.ui.elder

import android.content.Context
import android.database.SQLException
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.IncidentState
import ro.vatra.core.net.Net
import ro.vatra.core.queue.HelpQueue
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PollWhileVisible
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.uiCall
import java.util.UUID

private const val TAG = "VatraHelpNow"

/**
 * „Ajutor acum” (F4). Arată IMEDIAT contactele de încredere cu apel direct, fără să aștepte serverul,
 * și în paralel pune cererea HELP_NOW în coada locală. Starea se vede separat: în așteptare, trimisă,
 * primită (polling la 3 s pe `GET /incidents/{id}` cât ecranul e deschis), preluată, închisă.
 *
 * requestId-ul se generează o singură dată și supraviețuiește rotirii: retrimiterea e idempotentă.
 */
@Composable
fun HelpNowScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val requestId = rememberSaveable { UUID.randomUUID().toString() }
    var contacts by remember { mutableStateOf<List<TrustedContact>?>(null) }
    var queueError by remember { mutableStateOf<String?>(null) }
    var incident by remember { mutableStateOf<IncidentOut?>(null) }
    var connectionProblem by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { contacts = loadTrustedContacts() }
    // Cererea pleacă doar dacă ecranul a fost deschis de butonul din aplicație (sau după o apăsare
    // explicită mai jos); rememberSaveable ține decizia peste rotire.
    var sendRequested by rememberSaveable { mutableStateOf(HelpNowLauncher.consume()) }
    LaunchedEffect(requestId, sendRequested) {
        if (sendRequested) queueError = enqueueHelpNow(context, requestId)
    }

    val outboxFlow = remember(requestId) { HelpQueue.observe(context, requestId) }
    val outbox by outboxFlow.collectAsStateWithLifecycle(initialValue = null)
    val incidentId = outbox?.incidentId
    PollWhileVisible(key = incidentId, enabled = incidentId != null && incident?.state != IncidentState.CLOSED) {
        val id = incidentId ?: return@PollWhileVisible
        when (val result = uiCall(TAG, "starea incidentului") { Net.api().incident(id) }) {
            is UiResult.Ok -> {
                incident = result.value
                connectionProblem = false
            }
            is UiResult.Error -> connectionProblem = true
        }
    }

    val openIncident = incident?.takeIf { it.state != IncidentState.CLOSED }
    HelpNowContent(
        contacts = contacts,
        onContactsChanged = { contacts = it },
        stage = if (sendRequested) helpStage(outbox, incident) else null,
        helperName = incident?.helperName,
        connectionProblem = connectionProblem,
        error = queueError ?: actionError,
        onSend = { sendRequested = true },
        onSafe = openIncident?.let { open ->
            {
                scope.launch {
                    when (val result = uiCall(TAG, "închiderea cererii") { Net.api().closeIncident(open.incidentId) }) {
                        is UiResult.Ok -> {
                            incident = open.copy(state = result.value.state)
                            actionError = null
                        }
                        is UiResult.Error -> actionError = result.message
                    }
                }
            }
        },
        onBack = { nav.popBackStack() },
    )
}

/**
 * Contactele întâi, mereu: apelul direct nu așteaptă cererea. [stage] null = nu s-a cerut nimic („Sună pe cineva”
 * de pe ecranul principal); atunci cererea pleacă doar la apăsarea butonului. [onSafe] null = nu e ce închide.
 */
@Composable
internal fun HelpNowContent(
    contacts: List<TrustedContact>?,
    onContactsChanged: (List<TrustedContact>) -> Unit,
    stage: HelpStage?,
    helperName: String?,
    connectionProblem: Boolean,
    error: String?,
    onSend: () -> Unit,
    onSafe: (() -> Unit)?,
    onBack: () -> Unit,
) {
    VatraScreen(title = if (stage == null) "Sună pe cineva" else "Sună pe cineva acum", onBack = onBack) {
        if (contacts == null) LoadingBlock() else TrustedContactsList(contacts, onContactsChanged)
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (stage == null) {
            InfoCard {
                Text("Vrei să anunți și familia?", style = MaterialTheme.typography.titleLarge)
                Text("Află doar că ai nevoie de ajutor.", style = MaterialTheme.typography.bodyLarge)
                BigButton(text = "Trimite cererea de ajutor", color = MaterialTheme.colorScheme.error, onClick = onSend)
            }
            return@VatraScreen
        }
        HelpStatusPanel(stage = stage, helperName = helperName, connectionProblem = connectionProblem)
        if (onSafe != null) SecondaryButton(text = "Sunt bine, închide cererea", onClick = onSafe)
        Text("Poți închide ecranul: cererea pleacă oricum.", style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Pune HELP_NOW în coadă. Contactele sunt deja pe ecran, deci o eroare aici nu oprește nimic:
 * omul vede mesajul și sună direct. @return null dacă a reușit, altfel mesajul pentru om.
 */
private suspend fun enqueueHelpNow(context: Context, requestId: String): String? {
    val failure = try {
        HelpQueue.enqueue(context, HelpKind.HELP_NOW, requestId = requestId)
        return null
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        e
    } catch (e: SQLException) {
        e
    } catch (e: IllegalStateException) {
        e
    }
    Log.e(TAG, "Cererea $requestId nu a putut intra în coadă (${failure.javaClass.simpleName})")
    return "Nu am putut pregăti cererea. Sună direct pe cineva de mai sus."
}
