package ro.vatra.ui.kids

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import ro.vatra.core.Session
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidSettingsUpdate
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private val LIMIT_RANGE = 5..24 * 60
private const val LIMIT_DIGITS = 4

/** Numele, treapta, limita de minute, PIN-ul, tutorii și ștergerea zonei. [onLeave] iese din ecranul copilului. */
@Composable
fun KidSettingsView(kid: KidOut, reload: suspend () -> Unit, onLeave: () -> Unit, onBack: () -> Unit) {
    val actions = rememberKidActions(reload)
    val save: (String, KidSettingsUpdate) -> Unit = { message, body ->
        actions.run(message, { kidCall("setările") { updateSettings(kid.id, body) } })
    }
    var myId by remember { mutableStateOf<String?>(null) }
    var adults by remember { mutableStateOf(emptyList<PersonRef>()) }
    LaunchedEffect(Unit) {
        myId = Session.member()?.id
        val family = loadFamily()
        if (family is UiResult.Ok) {
            adults = family.value.members.filter { it.role == Role.ADULT }.map { PersonRef(it.id, it.displayName) }
        }
    }
    KidSettingsContent(kid, myId, adults, actions, save, onLeave, onBack)
}

@Composable
fun KidSettingsContent(
    kid: KidOut,
    myId: String?,
    adults: List<PersonRef>,
    actions: KidActions,
    save: (String, KidSettingsUpdate) -> Unit,
    onLeave: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Setări și tutori", onBack = onBack) {
        ActionMessages(actions)
        NameSection(kid, actions.busy, save)
        TierSection(kid, actions.busy, save)
        LimitSection(kid, actions.busy, save)
        PinSection(kid, actions.busy, save)
        GuardiansSection(kid, myId, adults, actions, onLeave)
        DeleteSection(kid, actions, onLeave)
    }
}

@Composable
private fun TierSection(kid: KidOut, busy: Boolean, save: (String, KidSettingsUpdate) -> Unit) {
    var tier by remember(kid.tier) { mutableIntStateOf(kid.tier) }
    SectionTitle("Treapta")
    TierPicker(selected = tier, onSelect = { tier = it })
    if (tier != kid.tier) {
        BigButton("Treci la treapta $tier", enabled = !busy, onClick = {
            save("Am trecut la treapta $tier.", KidSettingsUpdate(tier = tier))
        })
    }
}

@Composable
private fun LimitSection(kid: KidOut, busy: Boolean, save: (String, KidSettingsUpdate) -> Unit) {
    var typed by remember(kid.dailyMinutes) { mutableStateOf(kid.dailyMinutes?.toString().orEmpty()) }
    val minutes = typed.toIntOrNull()
    SectionTitle("Limita pe zi")
    InfoCard {
        Text(
            kid.dailyMinutes?.let { "Acum: ${KidTexts.minutes(it)} de YouTube, adunate de pe televizor și browser." }
                ?: "Acum: fără limită.",
            style = MaterialTheme.typography.bodyLarge,
        )
        VatraField(
            value = typed,
            onValueChange = { value -> typed = value.filter { it in '0'..'9' }.take(LIMIT_DIGITS) },
            label = "Minute pe zi",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        SecondaryButton(
            text = "Salvează limita",
            enabled = !busy && minutes != null && minutes in LIMIT_RANGE && minutes != kid.dailyMinutes,
            onClick = { save("Am salvat limita.", KidSettingsUpdate(dailyMinutes = minutes)) },
        )
        if (kid.dailyMinutes != null) {
            SmallLink("Fără limită", onClick = { if (!busy) save("Am scos limita.", KidSettingsUpdate(noLimit = true)) })
        }
    }
}

@Composable
private fun NameSection(kid: KidOut, busy: Boolean, save: (String, KidSettingsUpdate) -> Unit) {
    var name by remember(kid.displayName) { mutableStateOf(kid.displayName) }
    SectionTitle("Numele")
    InfoCard {
        VatraField(
            value = name,
            onValueChange = { name = it.take(NAME_MAX_LENGTH) },
            label = "Numele copilului",
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        SecondaryButton(
            text = "Salvează numele",
            enabled = !busy && name.isNotBlank() && name.trim() != kid.displayName,
            onClick = { save("Am schimbat numele.", KidSettingsUpdate(displayName = name.trim())) },
        )
    }
}

@Composable
private fun DeleteSection(kid: KidOut, actions: KidActions, onLeave: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        ConfirmDialog(
            title = "Ștergi zona copilului?",
            text = KidDeleteTexts.confirm(kid.displayName),
            confirm = "Șterge tot",
            onConfirm = {
                actions.run("Am șters zona copilului.", {
                    kidCall("ștergerea zonei") { deleteKidZone(kid.id) }
                }) { onLeave() }
            },
            onDismiss = { confirm = false },
            destructive = true,
        )
    }
    GroupedList {
        ListRow(
            title = "Șterge zona copilului",
            titleColor = MaterialTheme.colorScheme.error,
            enabled = !actions.busy,
            onClick = { confirm = true },
            trailing = {},
        )
    }
    SectionNote(KidDeleteTexts.NOTE)
}

internal object KidDeleteTexts {

    /** Ce se șterge: tot ce are Vatra despre copil, contul lui și toate dispozitivele lui. */
    fun confirm(name: String): String =
        "Se șterg profilul și contul ${RomanianNames.genitive(name)}, istoricul, lista aprobată, alertele și " +
            "setările. Telefonul, televizorul și browserul lui se deconectează. Nu se pot aduce înapoi."

    const val NOTE =
        "Un minor care a intrat în familie cu o invitație veche rămâne în familie, dar fără zona copilului."
}
