package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.core.model.KidAlertOut
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.KidTopic
import ro.vatra.core.model.RequestAnswer
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.formatLocalTime

/** O cerere „Cer voie”: ce vrea copilul, tema și „Da”, „Da, tot canalul”, „Nu”. */
@Composable
fun RequestCard(kidName: String, request: KidRequestOut, busy: Boolean, onAnswer: (RequestAnswer, String) -> Unit) {
    var topic by rememberSaveable(request.id) { mutableStateOf<KidTopic?>(null) }
    ColorCard(VatraColors.EmberContainer) {
        Text("$kidName îți cere voie", style = MaterialTheme.typography.titleLarge)
        Text(formatLocalTime(request.createdAt), style = MaterialTheme.typography.bodySmall)
        ItemRow(request.item)
        if (request.item.kind != TargetKind.SITE) TopicPicker(topic) { topic = it }
        BigButton("Da", enabled = !busy, onClick = {
            onAnswer(RequestAnswer(approve = true, topic = topic), "Am aprobat. Copilul vede imediat.")
        })
        if (request.item.kind == TargetKind.VIDEO && request.channel != null) {
            SecondaryButton("Da, tot canalul", enabled = !busy, onClick = {
                onAnswer(
                    RequestAnswer(approve = true, wholeChannel = true, topic = topic),
                    "Am aprobat tot canalul „${request.channel.title}”.",
                )
            })
        }
        SecondaryButton("Nu", enabled = !busy, onClick = {
            onAnswer(RequestAnswer(approve = false), "Am răspuns „Nu”. Rămâne blocat; poți schimba din „Aprobat și blocat”.")
        })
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
    fresh.forEach { AlertCard(it) }
    if (fresh.isNotEmpty()) SecondaryButton("Am citit", enabled = !busy, onClick = onSeen)
    if (old.isEmpty()) return
    if (showOld) old.forEach { AlertCard(it) }
    SmallLink(
        if (showOld) "Ascunde alertele citite" else "Alerte citite (${old.size})",
        onClick = { showOld = !showOld },
    )
}

@Composable
private fun AlertCard(alert: KidAlertOut) {
    ColorCard(if (alert.seen) VatraColors.PaperMuted else VatraColors.DangerContainer) {
        Text(alert.category.label, style = MaterialTheme.typography.titleLarge)
        Text(formatLocalTime(alert.createdAt), style = MaterialTheme.typography.bodySmall)
        Text(
            "O căutare a copilului arată că ar putea avea nevoie de tine. Nu păstrăm ce a scris.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Bullets(alert.advice)
    }
}
