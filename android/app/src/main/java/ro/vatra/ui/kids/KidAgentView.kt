package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.AgentSettingsOut
import ro.vatra.core.model.AgentSettingsUpdate
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.SwitchRow
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private val MINUTES_RANGE = 5..600
private const val MINUTES_STEP = 5
private const val MINUTES_DIGITS = 3

private val ALONE = listOf(
    "Răspunde la cererile clare: aprobă ce se potrivește cu profilul scris de tine și refuză ce nu.",
    "Adaugă în lista copilului video-uri și canale care i se potrivesc.",
    "Schimbă minutele și treapta, doar între limitele de mai jos.",
)

private val STILL_YOURS = listOf(
    "Cazurile îndoielnice ajung la tine, ca până acum.",
    "Hotărârea ta bate mereu ce a hotărât Vatra.",
    "Vezi fiecare decizie în „Ce a hotărât Vatra” și o poți întoarce.",
)

/** „Agentul familiei”: pornit sau oprit și limitele în care hotărăște singur. Fiecare schimbare se trimite pe loc. */
@Composable
fun KidAgentView(kid: KidOut, reload: suspend () -> Unit, onWriteProfile: () -> Unit, onBack: () -> Unit) {
    var settings by remember { mutableStateOf<AgentSettingsOut?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(kid.id) {
        when (val result = kidCall("agentul familiei") { agentSettings(kid.id) }) {
            is UiResult.Ok -> settings = result.value
            is UiResult.Error -> error = result.message
        }
    }
    val actions = rememberKidActions(reload)
    KidAgentContent(settings, error, actions, onWriteProfile, onBack) { message, body ->
        actions.run(message, { kidCall("setările agentului") { updateAgent(kid.id, body) } }) { settings = it }
    }
}

@Composable
fun KidAgentContent(
    settings: AgentSettingsOut?,
    error: String?,
    actions: KidActions,
    onWriteProfile: () -> Unit,
    onBack: () -> Unit,
    save: (String, AgentSettingsUpdate) -> Unit,
) {
    VatraScreen(title = "Agentul familiei", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        if (settings == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (!settings.hasParentProfile) {
            InfoCard(color = VatraColors.EmberContainer) {
                Text("Scrie întâi „Ce știi tu”", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Vatra hotărăște după profilul scris de tine. Fără el, agentul nu poate porni.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                SecondaryButton("Scrie profilul", onClick = onWriteProfile)
            }
        }
        GroupedList {
            SwitchRow(
                title = "Vatra hotărăște cazurile clare",
                detail = if (settings.enabled) "Pornit" else "Oprit: toate cererile ajung la tine",
                checked = settings.enabled,
                // Oprirea rămâne mereu la îndemână.
                enabled = !actions.busy && (settings.hasParentProfile || settings.enabled),
                onChange = { on ->
                    save(if (on) "Agentul familiei e pornit." else "Agentul familiei e oprit.", settings.update().copy(enabled = on))
                },
            )
        }
        SectionTitle("Ce face singură")
        InfoCard { Bullets(ALONE) }
        SectionTitle("Ce rămâne la tine")
        InfoCard { Bullets(STILL_YOURS) }
        MinutesSection(settings, actions.busy, save)
        MaxTierSection(settings, actions.busy, save)
    }
}

@Composable
private fun MinutesSection(settings: AgentSettingsOut, busy: Boolean, save: (String, AgentSettingsUpdate) -> Unit) {
    val min = settings.minMinutes
    val max = settings.maxMinutes
    var typedMin by rememberSaveable(min, max) { mutableStateOf(min?.toString().orEmpty()) }
    var typedMax by rememberSaveable(min, max) { mutableStateOf(max?.toString().orEmpty()) }
    val newMin = typedMin.toIntOrNull()
    val newMax = typedMax.toIntOrNull()
    SectionTitle("Minutele pe zi")
    InfoCard {
        Text(KidAgentTexts.minutesNow(settings), style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MinutesField("Cel puțin", typedMin, busy, Modifier.weight(1f)) { typedMin = it }
            MinutesField("Cel mult", typedMax, busy, Modifier.weight(1f)) { typedMax = it }
        }
        val backwards = newMin != null && newMax != null && newMin > newMax
        SecondaryText(
            if (backwards) {
                "Minimul nu poate fi mai mare decât maximul."
            } else {
                "Scrie-le pe amândouă, între 5 și 600, din 5 în 5. Vatra schimbă limita zilnică doar între ele."
            },
        )
        SecondaryButton(
            text = "Salvează minutele",
            enabled = !busy && isValid(newMin) && isValid(newMax) && !backwards && (newMin != min || newMax != max),
            onClick = { save("Am salvat minutele.", settings.update().copy(minMinutes = newMin, maxMinutes = newMax)) },
        )
        if (min != null || max != null) {
            SmallLink("Vatra să nu schimbe minutele", onClick = {
                if (!busy) save("Vatra nu mai schimbă minutele.", settings.update().copy(minMinutes = null, maxMinutes = null))
            })
        }
    }
}

@Composable
private fun MinutesField(label: String, value: String, busy: Boolean, modifier: Modifier, onChange: (String) -> Unit) {
    VatraField(
        value = value,
        onValueChange = { typed -> onChange(typed.filter { it in '0'..'9' }.take(MINUTES_DIGITS)) },
        label = label,
        modifier = modifier,
        enabled = !busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

private fun isValid(minutes: Int?): Boolean = minutes != null && minutes in MINUTES_RANGE && minutes % MINUTES_STEP == 0

@Composable
private fun MaxTierSection(settings: AgentSettingsOut, busy: Boolean, save: (String, AgentSettingsUpdate) -> Unit) {
    var tier by rememberSaveable(settings.maxTier) { mutableIntStateOf(settings.maxTier) }
    SectionTitle("Cel mult până la treapta")
    TierPicker(selected = tier, onSelect = { tier = it })
    SectionNote("Peste treapta aleasă, Vatra nu urcă singură. O poți schimba tu oricând, din „Setări și tutori”.")
    if (tier != settings.maxTier) {
        BigButton("Cel mult treapta $tier", enabled = !busy, onClick = {
            save("Vatra poate urca singură cel mult la treapta $tier.", settings.update().copy(maxTier = tier))
        })
    }
}

/** Serverul cere tot conținutul la fiecare schimbare. */
private fun AgentSettingsOut.update() = AgentSettingsUpdate(enabled, minMinutes, maxMinutes, maxTier)
