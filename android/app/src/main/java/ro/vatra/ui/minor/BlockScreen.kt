package ro.vatra.ui.minor

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.core.model.APPEAL_REASON_MAX_LENGTH
import ro.vatra.core.model.AppealRequest
import ro.vatra.core.model.isValidDomain
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.shield.ShieldTexts
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraMinor"

/** Contestația: nescrisă, în drum, plecată sau eșuată. */
sealed interface AppealState {
    data object Idle : AppealState
    data object Sending : AppealState
    data object Sent : AppealState
    data class Failed(val message: String) : AppealState
}

/**
 * Ecranul de blocare: categoria, de ce, și „Cred că e o greșeală” (`POST /shield/appeals`).
 * Domeniul se vede doar aici, pe telefonul minorului; spre tutore pleacă doar în zona copilului, după informare
 * (BlockedReports), iar textul o spune.
 *
 * @param category valoarea din JSON (Category.wire), ex. "gambling".
 */
@Composable
fun BlockScreen(nav: NavController, domain: String, category: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val zone = rememberKidZone()
    val canAppeal = remember(domain) { isValidDomain(domain) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var appeal by remember { mutableStateOf<AppealState>(AppealState.Idle) }

    LaunchedEffect(Unit) { KidZone.refresh(context) }

    BlockContent(
        domain = domain,
        category = category,
        zone = zone,
        canAppeal = canAppeal,
        appeal = if (sent) AppealState.Sent else appeal,
        onAppeal = { reason ->
            appeal = AppealState.Sending
            scope.launch {
                appeal = try {
                    Net.api().appeal(AppealRequest(domain, reason.trim()))
                    sent = true
                    AppealState.Sent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // HttpException, IOException, SerializationException, IllegalArgumentException → mesaj pe înțeles.
                    Log.w(TAG, "Contestația nu a plecat: ${e.javaClass.simpleName}")
                    AppealState.Failed(NetErrors.userMessage(e))
                }
            }
        },
        onBack = { if (!nav.popBackStack()) nav.navigate(Routes.minorHome) },
    )
}

@Composable
fun BlockContent(
    domain: String,
    category: String,
    zone: KidZoneInfo?,
    canAppeal: Boolean,
    appeal: AppealState,
    onAppeal: (String) -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = null, onBack = onBack) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_shield_fill),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dp),
                )
            }
            Text(
                "Am blocat acest site",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (domain.isNotBlank()) Text(domain, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                "Motivul: ${ShieldTexts.categoryLabel(category)}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        MessageBox(KidZoneTexts.block(zone))
        AppealBlock(canAppeal, appeal, onAppeal)
    }
}

@Composable
private fun AppealBlock(canAppeal: Boolean, appeal: AppealState, onAppeal: (String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    when {
        appeal == AppealState.Sent ->
            MessageBox("Am trimis. Până se verifică, regula rămâne activă.", MessageKind.SUCCESS)
        !canAppeal -> MessageBox("Pentru acest site nu pot trimite o contestație.")
        else -> InfoCard {
            val sending = appeal == AppealState.Sending
            Text("Crezi că e o greșeală?", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it.take(APPEAL_REASON_MAX_LENGTH) },
                label = { Text("De ce crezi asta? (opțional)") },
                modifier = Modifier.fillMaxWidth(),
                enabled = !sending,
                minLines = 2,
            )
            if (appeal is AppealState.Failed) MessageBox(appeal.message, MessageKind.ERROR)
            SecondaryButton(
                text = if (sending) "Se trimite…" else "Cere să fie verificat",
                onClick = { onAppeal(reason) },
                enabled = !sending,
            )
        }
    }
}
