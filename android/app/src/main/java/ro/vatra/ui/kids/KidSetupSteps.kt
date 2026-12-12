package ro.vatra.ui.kids

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.StepHeader
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

/*
 * Pașii lui „Adaugă copil”, câte un ecran scurt. Fiecare ține singur ce scrie omul în câmpuri (parolele, PIN-urile
 * și numele de utilizator doar în `remember`) și anunță `KidSetupView` prin callback-uri; rețeaua e acolo, nu aici.
 * Așa pot fi desenați și în capturi.
 */

internal const val SETUP_STEP_COUNT = 4
private const val MIN_USERNAME = 3

@Composable
private fun SetupFrame(title: String, step: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    VatraScreen(title = title, onBack = onBack) {
        StepHeader(step, SETUP_STEP_COUNT)
        content()
    }
}

/** Pasul 1: acordul tutorelui. Nimic nu pleacă fără bifă. */
@Composable
internal fun SetupConsentStep(title: String, onNext: () -> Unit, onCancel: () -> Unit) {
    var agreed by rememberSaveable { mutableStateOf(false) }
    SetupFrame(title, step = 1, onBack = onCancel) {
        SectionTitle("Înainte să începi")
        InfoCard { Bullets(KidTexts.CONSENT_POINTS) }
        GroupedList {
            CheckRow("Sunt de acord și vreau să fiu tutorele copilului.", checked = agreed, onChange = { agreed = it })
        }
        BigButton("Continuă", enabled = agreed, onClick = onNext)
        SmallLink("Renunț", onClick = onCancel)
    }
}

/**
 * Pasul 2: numele (doar la un copil nou, [askName]) și treapta. De aici se creează copilul, o singură dată;
 * după el, orice pas care eșuează se poate relua din ecranul copilului.
 */
@Composable
internal fun SetupTierStep(
    title: String,
    askName: Boolean,
    actions: KidActions,
    onCreate: (name: String, tier: Int) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var tier by rememberSaveable { mutableStateOf<Int?>(null) }
    SetupFrame(title, step = 2, onBack = onBack) {
        if (askName) {
            VatraField(
                value = name,
                onValueChange = { name = it.take(NAME_MAX_LENGTH) },
                label = "Numele copilului",
                enabled = !actions.busy,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        }
        SectionTitle("Alege treapta")
        TierPicker(selected = tier, onSelect = { tier = it })
        SectionNote("Vârstele sunt doar un reper. O poți schimba oricând.")
        ActionMessages(actions)
        val chosen = tier
        BigButton(
            text = if (actions.busy) "Se pornește…" else "Pornește zona copilului",
            enabled = chosen != null && (!askName || name.isNotBlank()) && !actions.busy,
            onClick = { if (chosen != null) onCreate(name.trim(), chosen) },
        )
    }
}

/** Pasul 3: PIN-ul părintelui, scris de două ori. „Nu acum” spune ce se pierde până îl pui. */
@Composable
internal fun SetupPinStep(
    kidName: String,
    actions: KidActions,
    onSave: (pin: String) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    SetupFrame("PIN-ul tău", step = 3, onBack = onBack) {
        SecondaryText("Zona ${RomanianNames.genitive(kidName)} e pornită. Mai ai de ales un PIN, doar al tău.")
        InfoCard {
            Text(KidPinTexts.WHAT_FOR, style = MaterialTheme.typography.bodyLarge)
            KidPinFields(pin, { pin = it }, again, { again = it }, enabled = !actions.busy)
        }
        ActionMessages(actions)
        BigButton(
            text = if (actions.busy) "Se salvează…" else "Salvează PIN-ul",
            enabled = pinsMatch(pin, again) && !actions.busy,
            onClick = { onSave(pin) },
        )
        SmallLink("Nu acum", onClick = onSkip)
        SectionNote(KidPinTexts.LATER)
    }
}

/** Pasul 4: are copilul telefon? Dacă da, urmează contul lui; dacă nu, doar televizorul și browserul. */
@Composable
internal fun SetupPhoneStep(kidName: String, onYes: () -> Unit, onNo: () -> Unit, onBack: () -> Unit) {
    SetupFrame("Copilul are telefon?", step = SETUP_STEP_COUNT, onBack = onBack) {
        InfoCard {
            Text("Telefonul ${RomanianNames.genitive(kidName)}", style = MaterialTheme.typography.titleLarge)
            SecondaryText(
                "Dacă are telefon, îi faci un cont și intră cu el: pe telefon are scutul și „Ajutor acum”. " +
                    "Fără telefon, zona merge pe televizor și în browser.",
            )
        }
        BigButton("Da, are telefon", onClick = onYes)
        SecondaryButton("Nu, nu are", onClick = onNo)
    }
}

/** Contul copilului: numele de utilizator și parola, pe care le alege tutorele. */
@Composable
internal fun SetupAccountStep(
    kidName: String,
    actions: KidActions,
    onSave: (username: String, password: String) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val mismatch = again.isNotEmpty() && password != again
    SetupFrame("Contul ${RomanianNames.genitive(kidName)}", step = SETUP_STEP_COUNT, onBack = onBack) {
        SecondaryText(
            "Cu numele și parola astea intră $kidName pe telefonul lui. Tot cu ele intră din nou dacă își schimbă " +
                "telefonul.",
        )
        InfoCard {
            KidAccountFields(
                username, { username = it }, password, { password = it }, again, { again = it },
                askUsername = true, enabled = !actions.busy,
            )
            if (mismatch) MessageBox(KidAccountTexts.MISMATCH, MessageKind.ERROR)
        }
        ActionMessages(actions)
        BigButton(
            text = if (actions.busy) "Se face contul…" else "Fă contul",
            enabled = username.length >= MIN_USERNAME && passwordsMatch(password, again) && !actions.busy,
            onClick = { onSave(username, password) },
        )
        SmallLink("Nu acum", onClick = onSkip)
        SectionNote("Contul îl poți face și mai târziu, din ecranul copilului.")
    }
}

/** „Pe telefonul copilului”: ce are de făcut acolo. [username] e null dacă ecranul s-a refăcut între timp. */
@Composable
internal fun SetupInstallStep(kidName: String, username: String?, onDone: () -> Unit) {
    SetupFrame("Pe telefonul ${RomanianNames.genitive(kidName)}", step = SETUP_STEP_COUNT, onBack = onDone) {
        InfoCard {
            Text("Contul e făcut", style = MaterialTheme.typography.titleLarge)
            if (username != null) SecondaryText("Numele de utilizator: $username")
            Bullets(KidAccountTexts.installSteps(kidName))
        }
        SecondaryText(
            "Când $kidName intră pe un dispozitiv nou, primești o notificare și poți scoate dispozitivul din ecranul " +
                "lui. Conectează și televizorul sau browserul, dacă vrei.",
        )
        BigButton("Gata", onClick = onDone)
    }
}

/** Fără telefon: zona e pornită, urmează televizorul sau browserul. */
@Composable
internal fun SetupDoneStep(kidName: String, onDone: () -> Unit) {
    SetupFrame("Zona e pornită", step = SETUP_STEP_COUNT, onBack = onDone) {
        InfoCard {
            Text("Conectează televizorul sau browserul", style = MaterialTheme.typography.titleLarge)
            SecondaryText(
                "Zona ${RomanianNames.genitive(kidName)} începe să lucreze când conectezi un televizor sau un " +
                    "browser. Din ecranul copilului alege „Televizor și browser” și scrie codul de pe ecranul lor.",
            )
        }
        BigButton("Deschide zona ${RomanianNames.genitive(kidName)}", onClick = onDone)
    }
}
