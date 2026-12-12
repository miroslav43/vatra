package ro.vatra.sensors.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
        if (approveLabel != null) SecondaryBigButton(label = approveLabel, onClick = onApprove)
    }
}

@Composable
private fun NoRiskContent(outcome: CheckOutcome, onDone: () -> Unit) {
    Banner(text = "Nu am observat nimic suspect", background = VatraColors.CalmContainer, color = VatraColors.Safe)
    if (outcome.detail.isNotBlank()) {
        Text(outcome.detail, style = MaterialTheme.typography.bodyLarge)
    }
    PrimaryBigButton(label = "Bine", onClick = onDone, color = VatraColors.Calm)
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
    Banner(
        text = outcome.headline.ifBlank { "Ai grijă cu acest mesaj." },
        background = if (high) VatraColors.DangerContainer else VatraColors.EmberContainer,
        color = if (high) VatraColors.Danger else VatraColors.Ember,
    )
    val labels = PatternLabels.of(outcome.patterns)
    if (labels.isNotEmpty()) {
        Text("Ce am observat:", style = MaterialTheme.typography.titleMedium)
        labels.forEach { label -> Text("•  $label", style = MaterialTheme.typography.bodyLarge) }
    }
    if (outcome.detail.isNotBlank()) {
        Text(outcome.detail, style = MaterialTheme.typography.bodyLarge)
    }
    PrimaryBigButton(label = "Sun pe cineva cunoscut", onClick = onCallSomeone)
    PrimaryBigButton(
        label = "Cere părerea ${RomanianNames.genitive(helperName)}",
        onClick = onAskOpinion,
        color = VatraColors.Calm,
        enabled = help !is HelpState.Queued,
    )
    HelpStatus(help, helperName)
    SecondaryBigButton(label = "Sar peste", onClick = onSkip)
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
    val color = if (help is HelpState.Failed) VatraColors.Danger else VatraColors.Ink
    Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
}

@Composable
private fun OfflineBadge() {
    Text(
        text = "Verificare fără internet: am verificat doar pe telefon, mai simplu decât de obicei.",
        style = MaterialTheme.typography.bodyMedium,
        color = VatraColors.Ink,
        modifier = Modifier
            .fillMaxWidth()
            .background(VatraColors.PaperMuted, RoundedCornerShape(12.dp))
            .padding(12.dp),
    )
}

/** Discret: textul nu a plecat de pe telefon (setarea „Verific mesajele doar pe telefon”). */
@Composable
private fun PhoneOnlyNote() {
    Text(
        text = "Verificat pe telefon",
        style = MaterialTheme.typography.bodyMedium,
        color = VatraColors.Ink,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun Banner(text: String, background: Color, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(20.dp))
            .padding(20.dp)
            .semantics { heading() },
    )
}
