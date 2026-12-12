package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidTopic
import ro.vatra.core.model.LookupResponse
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.plans.ChoiceRow
import ro.vatra.ui.theme.VatraDimens

/*
 * Bucăți comune ale ecranelor „Copiii mei” și ale lui „Partajează”: ținta cu imagine, tema, treapta, confirmarea.
 */

@Composable
fun ColorCard(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = color, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** Un video, un canal sau un site: miniatura, titlul și canalul. */
@Composable
fun ItemRow(item: ItemOut) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.kind != TargetKind.SITE) {
            RemoteImage(item.imageUrl, Modifier.size(width = 104.dp, height = 58.dp).clip(MaterialTheme.shapes.small))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(KidTexts.itemSubtitle(item), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (item.embeddable == false) {
        Text(
            "Autorul nu permite pornirea lui în alte aplicații, deci pe televizor nu va merge.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** „Tema: Muzică”; tema o alege părintele și ajută la profil. Se poate lăsa nealeasă. */
@Composable
fun TopicPicker(selected: KidTopic?, onSelect: (KidTopic?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Text("Tema: ${selected?.label ?: "nealeasă"} ▾", style = MaterialTheme.typography.labelLarge)
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Ce temă are?") },
        text = {
            Column(modifier = Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                (listOf<KidTopic?>(null) + KidTopic.entries).forEach { topic ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = topic == selected, role = Role.RadioButton) {
                                onSelect(topic)
                                open = false
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = topic == selected, onClick = null)
                        Text(topic?.label ?: "Fără temă", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Închide") } },
    )
}

/** Cele trei trepte, cu explicații. */
@Composable
fun TierPicker(selected: Int?, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KidTexts.TIERS.forEach { tier ->
            ChoiceRow(
                selected = tier == selected,
                title = KidTexts.tierTitle(tier),
                detail = KidTexts.tierDetail(tier),
                onClick = { onSelect(tier) },
            )
        }
    }
}

/**
 * Ce s-a găsit la un link: video-ul sau tot canalul, și tema. [actions] primește ținta aleasă și pune butoanele
 * („Aprobă”, „Blochează” sau „Aprobă pentru …”).
 */
@Composable
fun LookupPanel(found: LookupResponse, actions: @Composable (ItemOut, KidTopic?) -> Unit) {
    var wholeChannel by rememberSaveable(found.item.target) { mutableStateOf(false) }
    var topic by rememberSaveable(found.item.target) { mutableStateOf<KidTopic?>(null) }
    val channel = found.channel
    ItemRow(found.item)
    if (channel != null && found.item.kind == TargetKind.VIDEO) {
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceRow(
                selected = !wholeChannel,
                title = "Doar acest video",
                detail = "Celelalte video-uri ale canalului rămân cum sunt.",
                onClick = { wholeChannel = false },
            )
            ChoiceRow(
                selected = wholeChannel,
                title = "Tot canalul „${channel.title}”",
                detail = "Și video-urile pe care canalul le va pune de acum înainte.",
                onClick = { wholeChannel = true },
            )
        }
    }
    val target = if (wholeChannel && channel != null) channel else found.item
    if (target.kind != TargetKind.SITE) TopicPicker(topic) { topic = it }
    actions(target, topic.takeIf { target.kind != TargetKind.SITE })
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunț") } },
    )
}

/** O listă cu puncte, câte un rând pe idee. */
@Composable
fun Bullets(lines: List<String>) {
    lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
}
