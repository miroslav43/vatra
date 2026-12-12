package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.KidAlertOut
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.KidTopic
import ro.vatra.core.model.RequestAnswer
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime

/** O cerere „Cer voie”: ce vrea copilul, tema și „Da”, „Da, tot canalul”, „Nu”. */
@Composable
fun RequestCard(kidName: String, request: KidRequestOut, busy: Boolean, onAnswer: (RequestAnswer, String) -> Unit) {
    var topic by rememberSaveable(request.id) { mutableStateOf<KidTopic?>(null) }
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill("Cere voie", VatraColors.Attention, VatraColors.EmberContainer)
            SecondaryText(formatLocalTime(request.createdAt))
        }
        val wish = if (request.item.kind == TargetKind.SITE) "vrea să deschidă" else "vrea să vadă"
        Text("$kidName $wish", style = MaterialTheme.typography.titleLarge)
        ItemRow(request.item)
        if (request.item.kind != TargetKind.SITE) TopicPicker(topic) { topic = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Nu", modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                onAnswer(RequestAnswer(approve = false), "Am răspuns „Nu”. Rămâne blocat; poți schimba din „Aprobat și blocat”.")
            })
            BigButton("Da", modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                onAnswer(RequestAnswer(approve = true, topic = topic), "Am aprobat. Copilul vede imediat.")
            })
        }
        if (request.item.kind == TargetKind.VIDEO && request.channel != null) {
            SecondaryButton("Da, tot canalul", enabled = !busy, onClick = {
                onAnswer(
                    RequestAnswer(approve = true, wholeChannel = true, topic = topic),
                    "Am aprobat tot canalul „${request.channel.title}”.",
                )
            })
        }
    }
}

/**
 * Alertele: categoria, ora și cum deschizi discuția. Textul căutării nu există nici pe server.
 * Cele citite rămân la îndemână, sub un link.
 */
@Composable
fun AlertsBlock(alerts: List<KidAlertOut>, busy: Boolean, onSeen: () -> Unit) {
    var showOld by rememberSaveable { mutableStateOf(false) }
    val (old, fresh) = alerts.partition { it.seen }
    // „Am citit” le marchează pe toate: la una singură stă în card, la mai multe, sub ele.
    val seenButton: @Composable () -> Unit = { SecondaryButton("Am citit", enabled = !busy, onClick = onSeen) }
    fresh.forEach { AlertCard(it, button = seenButton.takeIf { fresh.size == 1 }) }
    if (fresh.size > 1) seenButton()
    if (old.isEmpty()) return
    if (showOld) old.forEach { AlertCard(it) }
    SmallLink(
        if (showOld) "Ascunde alertele citite" else "Alerte citite (${old.size})",
        onClick = { showOld = !showOld },
    )
}

@Composable
private fun AlertCard(alert: KidAlertOut, button: (@Composable () -> Unit)? = null) {
    InfoCard(color = if (alert.seen) VatraColors.Paper else VatraColors.DangerContainer) {
        Text(alert.category.label, style = MaterialTheme.typography.titleLarge)
        SecondaryText(formatLocalTime(alert.createdAt))
        Text(
            "O căutare a copilului arată că ar putea avea nevoie de tine. Nu păstrăm ce a scris.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Bullets(alert.advice)
        button?.invoke()
    }
}
