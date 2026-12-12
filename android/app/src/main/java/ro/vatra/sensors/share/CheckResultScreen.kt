package ro.vatra.sensors.share

import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.BigButton
import ro.vatra.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.Risk
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/**
 * Rezultatul verificării unui mesaj (F2): titlul mare, ce s-a observat și trei butoane.
 * - „Sun pe cineva cunoscut”: ACTION_DIAL către primul om de sprijin;
 * - „Cere părerea lui …”: HELP_REQUEST / ASKED_FOR_OPINION prin coada locală;
 * - „Sar peste”: închide și nu trimite nimic.
 * La risc „none”: „Nu am observat nimic suspect” și un singur buton, „Bine”.
 * [approveLabel]: mesajul conține un link YouTube, iar omul e tutorele unui copil („Aprobă pentru …”).
 * Sus, după drum: „Verificare fără internet” (rezerva) sau, discret, „Verificat pe telefon” (setarea).
 */
@Composable
fun CheckResultScreen(
    outcome: CheckOutcome,
    helperName: String?,
    help: HelpState,
    onCallSomeone: () -> Unit,
    onAskOpinion: () -> Unit,
    onSkip: () -> Unit,
    approveLabel: String? = null,
    onApprove: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        when (outcome.origin) {
            CheckOrigin.PHONE_FALLBACK -> OfflineBadge()
            CheckOrigin.PHONE_ONLY -> PhoneOnlyNote()
            CheckOrigin.SERVER -> Unit
        }
        if (outcome.risk == Risk.NONE) {
            NoRiskContent(outcome, onDone = onSkip)
        } else {
            RiskContent(outcome, helperName, help, onCallSomeone, onAskOpinion, onSkip)
        }
        if (approveLabel != null) SecondaryButton(approveLabel, onClick = onApprove)
    }
}

@Composable
private fun NoRiskContent(outcome: CheckOutcome, onDone: () -> Unit) {
    Verdict("Nu am observat nimic suspect", R.drawable.ic_check_circle, VatraColors.Safe, VatraColors.SafeContainer)
    if (outcome.detail.isNotBlank()) {
        Text(outcome.detail, style = MaterialTheme.typography.bodyLarge)
    }
    BigButton("Bine", onClick = onDone)
}

@Composable
private fun RiskContent(
    outcome: CheckOutcome,
    helperName: String?,
    help: HelpState,
    onCallSomeone: () -> Unit,
    onAskOpinion: () -> Unit,
    onSkip: () -> Unit,
) {
    val high = outcome.risk == Risk.HIGH
    Verdict(
        text = outcome.headline.ifBlank { "Ai grijă cu acest mesaj." },
        icon = R.drawable.ic_warning,
        color = if (high) MaterialTheme.colorScheme.error else VatraColors.Attention,
        container = if (high) VatraColors.DangerContainer else VatraColors.EmberContainer,
    )
    val labels = PatternLabels.of(outcome.patterns)
    if (labels.isNotEmpty()) {
        InfoCard {
            Text("Ce am observat", style = MaterialTheme.typography.titleMedium)
            labels.forEach { label ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_error),
                        contentDescription = null,
                        tint = if (high) MaterialTheme.colorScheme.error else VatraColors.Attention,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    if (outcome.detail.isNotBlank()) {
        Text(outcome.detail, style = MaterialTheme.typography.bodyLarge)
    }
    BigButton("Sun pe cineva cunoscut", onClick = onCallSomeone, icon = R.drawable.ic_call_fill)
    SecondaryButton(
        text = "Cere părerea ${RomanianNames.genitive(helperName)}",
        onClick = onAskOpinion,
        enabled = help !is HelpState.Queued,
    )
    HelpStatus(help, helperName)
    SmallLink("Sar peste", onClick = onSkip)
}

@Composable
private fun HelpStatus(help: HelpState, helperName: String?) {
    val who = helperName?.takeIf { it.isNotBlank() } ?: "familie"
    val text = when (help) {
        HelpState.Idle -> return
        is HelpState.Failed -> help.message
        is HelpState.Queued -> when (help.status) {
            DeliveryStatus.PENDING -> "Am pregătit cererea pentru $who. Pleacă imediat ce e internet."
            DeliveryStatus.SENT -> "Cererea a plecat spre $who."
            DeliveryStatus.DELIVERED, DeliveryStatus.ACKNOWLEDGED -> "Gata: $who a primit cererea."
            DeliveryStatus.FAILED -> "Cererea nu a putut pleca. Sună pe cineva cunoscut."
        }
    }
    val failed = help is HelpState.Failed || (help is HelpState.Queued && help.status == DeliveryStatus.FAILED)
    MessageBox(text, if (failed) MessageKind.ERROR else MessageKind.SUCCESS)
}

@Composable
private fun OfflineBadge() {
    MessageBox("Verificare fără internet: am verificat doar pe telefon, mai simplu decât de obicei.")
}

/** Discret: textul nu a plecat de pe telefon (setarea „Verific mesajele doar pe telefon”). */
@Composable
private fun PhoneOnlyNote() {
    Text(
        text = "Verificat pe telefon",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Verdictul, primul lucru de pe ecran: pictograma și propoziția, pe fundalul culorii lui. */
@Composable
internal fun Verdict(text: String, @DrawableRes icon: Int, color: Color, container: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(container, MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(56.dp))
        Text(
            text,
            style = MaterialTheme.typography.headlineSmall,
            color = color,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
    }
}
