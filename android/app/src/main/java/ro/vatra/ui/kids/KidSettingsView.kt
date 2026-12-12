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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ro.vatra.core.Session
import ro.vatra.core.model.GuardianAdd
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidSettingsUpdate
import ro.vatra.core.model.ThemeNotify
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private val LIMIT_RANGE = 5..24 * 60
private const val LIMIT_DIGITS = 4
private val PIN_LENGTH = 4..8

/** Treapta, limita de minute, PIN-ul, tutorii și ștergerea zonei. [onLeave] iese din ecranul copilului. */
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
        TierSection(kid, actions.busy, save)
        LimitSection(kid, actions.busy, save)
        PinSection(kid, actions.busy, save)
        ThemeNotifySection(kid, actions)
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

/** Notificarea săptămânală, doar pentru tutorele acesta: oprită implicit, pornită de el (principiul 9). */
@Composable
private fun ThemeNotifySection(kid: KidOut, actions: KidActions) {
    var on by remember(kid.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(kid.id) {
        (kidCall("notificarea săptămânală") { themeNotify(kid.id) } as? UiResult.Ok)?.let { on = it.value.on }
    }
    val current = on ?: return
    InfoCard {
        Text("Anunță-mă despre temele grele", style = MaterialTheme.typography.titleLarge)
        Text(
            "Cel mult o dată pe săptămână, când profilul arată că au crescut mult căutările sau video-urile despre " +
                "violență, arme, extremism, droguri, pariuri sau sex. Notificarea nu spune ce și nici despre cine; " +
                "vine după orele tale de liniște. Alertele grave vin oricum, imediat.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(if (current) "Acum: pornită, doar pentru tine." else "Acum: oprită.", style = MaterialTheme.typography.bodyMedium)
        SecondaryButton(if (current) "Oprește notificarea" else "Pornește notificarea", enabled = !actions.busy, onClick = {
            val wanted = !current
            actions.run(
                if (wanted) "Te anunțăm când temele grele cresc mult." else "Am oprit notificarea.",
                { kidCall("notificarea săptămânală") { setThemeNotify(kid.id, ThemeNotify(wanted)) } },
            ) { on = it.on }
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
private fun PinSection(kid: KidOut, busy: Boolean, save: (String, KidSettingsUpdate) -> Unit) {
    var pin by remember { mutableStateOf("") }
    SectionTitle("PIN pentru adulți")
    InfoCard {
        Text(
            "Pe televizor și în browser, PIN-ul pornește „Pauză pentru adulți”: două ore fără reguli și fără istoric. " +
                if (kid.hasPin) "Ai deja un PIN; aici îl schimbi." else "Încă nu ai ales un PIN.",
            style = MaterialTheme.typography.bodyLarge,
        )
        VatraField(
            value = pin,
            onValueChange = { value -> pin = value.filter { it in '0'..'9' }.take(PIN_LENGTH.last) },
            label = "Între 4 și 8 cifre",
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        SecondaryButton("Salvează PIN-ul", enabled = !busy && pin.length in PIN_LENGTH, onClick = {
            save("Am salvat PIN-ul.", KidSettingsUpdate(pin = pin))
            pin = ""
        })
    }
}

@Composable
private fun GuardiansSection(kid: KidOut, myId: String?, adults: List<PersonRef>, actions: KidActions, onLeave: () -> Unit) {
    var toRemove by remember { mutableStateOf<PersonRef?>(null) }

    toRemove?.let { person ->
        val self = person.id == myId
        ConfirmDialog(
            title = if (self) "Nu mai vrei să fii tutore?" else "Scoți pe ${person.displayName} dintre tutori?",
            text = if (self) "Nu vei mai vedea nimic din zona copilului." else "Nu va mai vedea nimic din zona copilului.",
            confirm = if (self) "Da, ies" else "Scoate",
            onConfirm = {
                actions.run("Am scos tutorele.", { kidCall("scoaterea tutorelui") { removeGuardian(kid.id, person.id) } }) {
                    if (self) onLeave()
                }
            },
            onDismiss = { toRemove = null },
            destructive = true,
        )
    }

    SectionTitle("Tutorii")
    GroupedList {
        kid.guardians.forEachIndexed { index, person ->
            if (index > 0) RowDivider()
            ListRow(
                title = if (person.id == myId) "${person.displayName} (tu)" else person.displayName,
                leading = { Avatar(person.displayName, person.id) },
                // Ultimul tutore nu se poate scoate; pentru asta se șterge zona.
                trailing = if (kid.guardians.size > 1) ({ RowAction("Scoate", enabled = !actions.busy) { toRemove = person } }) else null,
            )
        }
        adults.filter { adult -> kid.guardians.none { it.id == adult.id } }.forEach { adult ->
            RowDivider()
            ListRow(
                title = adult.displayName,
                detail = "Nu e tutore",
                leading = { Avatar(adult.displayName, adult.id) },
                trailing = {
                    RowAction("Adaugă", enabled = !actions.busy) {
                        actions.run("${adult.displayName} e acum tutore.", {
                            kidCall("adăugarea tutorelui") { addGuardian(kid.id, GuardianAdd(adult.id)) }
                        })
                    }
                },
            )
        }
    }
    SectionNote("Doar tutorii văd zona copilului și răspund la cereri.")
}

@Composable
private fun DeleteSection(kid: KidOut, actions: KidActions, onLeave: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        ConfirmDialog(
            title = "Ștergi zona copilului?",
            text = "Se șterg istoricul, profilul, lista aprobată, alertele și setările ${RomanianNames.genitive(kid.displayName)}, iar " +
                "televizorul și browserul se deconectează. Nu se pot aduce înapoi.",
            confirm = "Șterge tot",
            onConfirm = {
                actions.run("Am șters zona copilului.", { kidCall("ștergerea zonei") { deleteKidZone(kid.id) } }) { onLeave() }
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
}
