package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import ro.vatra.core.model.MessageAlertOut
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
        val wish = when (request.item.kind) {
            TargetKind.VIDEO, TargetKind.CHANNEL -> "vrea să vadă"
            TargetKind.SITE -> "vrea să deschidă"
            TargetKind.APP -> "îți cere voie pentru o aplicație"
        }
        Text("$kidName $wish", style = MaterialTheme.typography.titleLarge)
        ItemRow(request.item)
        if (request.item.hasTopic) TopicPicker(topic) { topic = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Nu", modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                val refused = if (request.item.kind == TargetKind.APP) {
                    "Am răspuns „Nu”. Rămâne oprită; poți schimba din „Telefonul copilului”."
                } else {
                    "Am răspuns „Nu”. Rămâne blocat; poți schimba din „Aprobat și blocat”."
                }
                onAnswer(RequestAnswer(approve = false), refused)
            })
            BigButton("Da", modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                // Telefonul citește regulile o dată pe minut, nu pe loc ca televizorul.
                val approved = if (request.item.kind == TargetKind.APP) {
                    "Am aprobat. Aplicația se deschide pe telefonul copilului în câteva minute."
                } else {
                    "Am aprobat. Copilul vede imediat."
                }
                onAnswer(RequestAnswer(approve = true, topic = topic), approved)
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
 * Alertele: categoria, ora și cum deschizi discuția. Textul căutării nu există nici pe server. La un mesaj primit de
 * copil se văd și aplicația, cine a scris și fragmentul, doar aici. Cele citite rămân la îndemână, sub un link.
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
        val message = alert.message
        Text(
            if (message == null) {
                "O căutare a copilului arată că ar putea avea nevoie de tine. Nu păstrăm ce a scris."
            } else {
                "Copilul a primit un mesaj care pare periculos."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        message?.let { MessageQuote(it) }
        Bullets(alert.advice)
        button?.invoke()
    }
}

/** Vorbele altcuiva, între ghilimele și pe fundalul lor: să nu pară nici ale copilului, nici ale aplicației. */
@Composable
private fun MessageQuote(message: MessageAlertOut) {
    Surface(color = VatraColors.Canvas, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryText("Aplicația: ${message.appTitle}")
            SecondaryText("Cine a scris: ${message.sender}")
            Text("„${message.fragment}”", style = MaterialTheme.typography.bodyLarge)
            SecondaryText("Sunt vorbele celui care a scris, nu ale copilului.")
        }
    }
}
