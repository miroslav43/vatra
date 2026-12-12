package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ro.vatra.core.model.KidAccountUpdate
import ro.vatra.core.model.KidClaim
import ro.vatra.core.model.KidCreate
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidSettingsUpdate
import ro.vatra.core.model.PersonRef
import ro.vatra.core.net.Net
import ro.vatra.core.net.accountCall

/** Unde e omul în „Adaugă copil”. Ordinea contează: de la PIN încolo copilul există deja. */
internal enum class SetupStep { CONSENT, TIER, PIN, PHONE, ACCOUNT, INSTALL, DONE }

/**
 * Copilul creat, ca să nu se creeze al doilea după o rotire a ecranului. Fără numele de utilizator: acela nu stă
 * în rememberSaveable.
 */
private val CreatedKidSaver = Saver<KidOut?, String>(
    save = { kid ->
        kid?.let { Net.json.encodeToString(KidOut.serializer(), it.copy(accountUsername = null)) }.orEmpty()
    },
    restore = { text ->
        text.takeIf { it.isNotEmpty() }?.let { Net.json.decodeFromString(KidOut.serializer(), it) }
    },
)

/**
 * Un singur „Adaugă copil”: acordul → numele și treapta → PIN-ul părintelui → „Copilul are telefon?” → contul lui.
 * [person] e minorul din familie care se preia (`POST /kids/{id}/claim`); null înseamnă un copil nou (`POST /kids`).
 *
 * Copilul se creează pe server o singură dată, la pasul cu treapta. De acolo încolo, orice pas care eșuează sau
 * e sărit lasă copilul făcut: „înapoi” iese din pași și duce la ecranul lui ([onReady]), nu creează altul.
 */
@Composable
fun KidSetupView(person: PersonRef?, onReady: (KidOut) -> Unit, onCancel: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(SetupStep.CONSENT) }
    var kid by rememberSaveable(stateSaver = CreatedKidSaver) { mutableStateOf<KidOut?>(null) }
    var username by remember { mutableStateOf<String?>(null) }
    // Câte o stare a acțiunilor pe pas, ca o eroare veche să nu apară pe pasul de dinainte.
    val actions = key(step) { rememberKidActions() }

    val created = kid
    // Fără copil creat nu are sens niciun pas de după treaptă (de exemplu, după ce ecranul s-a refăcut).
    val current = if (created == null && step.ordinal > SetupStep.TIER.ordinal) SetupStep.TIER else step
    val finish: () -> Unit = { if (created != null) onReady(created) else onCancel() }
    val goBack: () -> Unit = {
        when (current) {
            SetupStep.CONSENT -> onCancel()
            SetupStep.TIER -> step = SetupStep.CONSENT
            SetupStep.PHONE -> step = SetupStep.PIN
            SetupStep.ACCOUNT -> step = SetupStep.PHONE
            SetupStep.PIN, SetupStep.INSTALL, SetupStep.DONE -> finish()
        }
    }
    BackHandler(onBack = goBack)

    when {
        current == SetupStep.CONSENT -> {
            val title = if (person == null) "Adaugă un copil" else "Zona pentru ${person.displayName}"
            SetupConsentStep(title, onNext = { step = SetupStep.TIER }, onCancel = onCancel)
        }
        current == SetupStep.TIER || created == null -> SetupTierStep(
            title = if (person == null) "Cine e copilul?" else "Treapta pentru ${person.displayName}",
            askName = person == null,
            actions = actions,
            onCreate = { name, tier ->
                actions.run(
                    success = null,
                    action = {
                        kidCall("pornirea zonei") {
                            if (person == null) {
                                createKid(KidCreate(name, tier))
                            } else {
                                claimKid(person.id, KidClaim(tier))
                            }
                        }
                    },
                    onOk = { made ->
                        kid = made
                        step = SetupStep.PIN
                    },
                )
            },
            onBack = goBack,
        )
        created != null -> SetupAfterCreate(
            kid = created,
            step = current,
            actions = actions,
            username = username,
            onStep = { step = it },
            onKid = { kid = it },
            onUsername = { username = it },
            onBack = goBack,
            onFinish = finish,
        )
    }
}

/** Pașii de după ce copilul există: PIN-ul, telefonul și contul lui. Fiecare salvează pe server, apoi merge. */
@Composable
private fun SetupAfterCreate(
    kid: KidOut,
    step: SetupStep,
    actions: KidActions,
    username: String?,
    onStep: (SetupStep) -> Unit,
    onKid: (KidOut) -> Unit,
    onUsername: (String) -> Unit,
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    when (step) {
        SetupStep.PIN -> SetupPinStep(
            kidName = kid.displayName,
            actions = actions,
            onSave = { pin ->
                actions.run(
                    success = null,
                    action = { kidCall("PIN-ul") { updateSettings(kid.id, KidSettingsUpdate(pin = pin)) } },
                    onOk = { updated ->
                        onKid(updated)
                        onStep(SetupStep.PHONE)
                    },
                )
            },
            onSkip = { onStep(SetupStep.PHONE) },
            onBack = onBack,
        )
        SetupStep.PHONE -> SetupPhoneStep(
            kidName = kid.displayName,
            onYes = { onStep(SetupStep.ACCOUNT) },
            onNo = { onStep(SetupStep.DONE) },
            onBack = onBack,
        )
        SetupStep.ACCOUNT -> SetupAccountStep(
            kidName = kid.displayName,
            actions = actions,
            onSave = { name, password ->
                actions.run(
                    success = null,
                    action = {
                        accountCall("contul copilului") { setKidAccount(kid.id, KidAccountUpdate(name, password)) }
                    },
                    onOk = { updated ->
                        onKid(updated)
                        onUsername(name)
                        onStep(SetupStep.INSTALL)
                    },
                )
            },
            onSkip = onFinish,
            onBack = onBack,
        )
        SetupStep.INSTALL -> SetupInstallStep(kid.displayName, username, onDone = onFinish)
        SetupStep.DONE -> SetupDoneStep(kid.displayName, onDone = onFinish)
        SetupStep.CONSENT, SetupStep.TIER -> Unit
    }
}
