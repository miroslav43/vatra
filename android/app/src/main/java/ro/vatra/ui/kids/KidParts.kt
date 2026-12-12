package ro.vatra.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidTopic
import ro.vatra.core.model.LookupResponse
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.theme.Choice
import ro.vatra.ui.theme.ChoiceGroup
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/*
 * Bucăți comune ale ecranelor „Copiii mei” și ale lui „Partajează”: ținta cu imagine, tema, treapta, confirmarea.
 */

/** Doar un video sau un canal are temă; la un site sau la o aplicație nu se întreabă. */
internal val ItemOut.hasTopic: Boolean get() = kind == TargetKind.VIDEO || kind == TargetKind.CHANNEL

/** Un video, un canal, un site sau o aplicație: imaginea, titlul și canalul. */
@Composable
fun ItemRow(item: ItemOut, note: String? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        when (item.kind) {
            TargetKind.VIDEO, TargetKind.CHANNEL ->
                RemoteImage(item.imageUrl, Modifier.size(width = 104.dp, height = 58.dp).clip(MaterialTheme.shapes.small))
            TargetKind.APP -> AppIcon(item.imageUrl)
            TargetKind.SITE -> Unit
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            SecondaryText(KidTexts.itemSubtitle(item))
            if (note != null) SecondaryText(note)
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
    Surface(
        color = VatraColors.Canvas,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().clickable(role = SemanticsRole.Button) { open = true },
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tema", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            SecondaryText(selected?.label ?: "Nealeasă")
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = VatraColors.Outline,
                modifier = Modifier.padding(start = 6.dp).size(22.dp),
            )
        }
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Ce temă are?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ChoiceGroup(
                    choices = listOf<Choice<KidTopic?>>(Choice(null, "Fără temă")) + KidTopic.entries.map { Choice(it, it.label) },
                    selected = selected,
                    onSelect = { topic ->
                        onSelect(topic)
                        open = false
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Închide", style = MaterialTheme.typography.labelLarge) } },
    )
}

/** Un rând cu bifă; se apasă tot. */
@Composable
internal fun CheckRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = SemanticsRole.Checkbox, onValueChange = onChange)
            .heightIn(min = VatraDimens.ButtonHeight)
            .padding(VatraDimens.Gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

/** Acțiunea scurtă de la capătul unui rând. [spoken]: ce citește TalkBack când textul singur nu spune despre ce e. */
@Composable
internal fun RowAction(text: String, enabled: Boolean, spoken: String = text, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = spoken },
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** Cele trei trepte, cu explicații. */
@Composable
fun TierPicker(selected: Int?, onSelect: (Int) -> Unit) {
    ChoiceGroup(
        choices = KidTexts.TIERS.map { Choice(it, KidTexts.tierTitle(it), KidTexts.tierDetail(it)) },
        selected = selected,
        onSelect = onSelect,
    )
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
        ChoiceGroup(
            choices = listOf(
                Choice(false, "Doar acest video", "Celelalte video-uri ale canalului rămân cum sunt."),
                Choice(true, "Tot canalul „${channel.title}”", "Și video-urile pe care canalul le va pune de acum înainte."),
            ),
            selected = wholeChannel,
            onSelect = { wholeChannel = it },
        )
    }
    val target = if (wholeChannel && channel != null) channel else found.item
    if (target.hasTopic) TopicPicker(topic) { topic = it }
    actions(target, topic.takeIf { target.hasTopic })
}
