package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ro.vatra.core.model.KidAccountUpdate
import ro.vatra.core.model.KidOut
import ro.vatra.core.net.accountCall
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraScreen

/**
 * Contul copilului: cu ce intră pe telefonul lui, pe televizor sau în browser. Îl face și îl schimbă doar tutorele
 * (`PUT /kids/{id}/account`); copilul n-are cod de recuperare, deci dacă uită parola, i-o schimbi tu.
 */
@Composable
fun KidAccountView(kid: KidOut, reload: suspend () -> Unit, onBack: () -> Unit) {
    val actions = rememberKidActions(reload)
    KidAccountContent(
        kid = kid,
        actions = actions,
        onSave = { username, password, logoutDevices, onDone ->
            val message = if (kid.accountUsername == null) "Contul e făcut." else "Am schimbat parola."
            actions.run(
                success = message,
                action = {
                    accountCall("contul copilului") {
                        setKidAccount(kid.id, KidAccountUpdate(username, password, logoutDevices))
                    }
                },
                onOk = { onDone() },
            )
        },
        onBack = onBack,
    )
}

/**
 * Fără rețea. [onSave] primește numele (null = rămâne cel vechi), parola și bifa „Deconectează dispozitivele”;
 * apelează `onDone` când serverul a primit, ca formularul să se golească.
 */
@Composable
fun KidAccountContent(
    kid: KidOut,
    actions: KidActions,
    onSave: (username: String?, password: String, logoutDevices: Boolean, onDone: () -> Unit) -> Unit,
    onBack: () -> Unit,
) {
    val current = kid.accountUsername
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var logoutDevices by remember { mutableStateOf(false) }
    val creating = current == null
    val mismatch = again.isNotEmpty() && password != again
    val ready = passwordsMatch(password, again) && (!creating || username.length >= MIN_USERNAME)

    VatraScreen(title = "Contul ${RomanianNames.genitive(kid.displayName)}", onBack = onBack) {
        if (creating) {
            InfoCard {
                Text("${kid.displayName} nu are încă un cont", style = MaterialTheme.typography.titleLarge)
                SecondaryText(
                    "Cu un cont, ${kid.displayName} intră pe telefonul lui cu numele și parola pe care le alegi " +
                        "tu. Tot cu ele poate intra din nou dacă își schimbă telefonul.",
                )
            }
        } else {
            InfoCard {
                SecondaryText("Numele de utilizator")
                Text(current.orEmpty(), style = MaterialTheme.typography.titleLarge)
                SecondaryText("Dacă uită parola, îi pui alta aici.")
            }
        }
        SectionTitle(if (creating) "Alege numele și parola" else "Schimbă parola")
        InfoCard {
            KidAccountFields(
                username = username,
                onUsername = { username = it },
                password = password,
                onPassword = { password = it },
                again = again,
                onAgain = { again = it },
                askUsername = creating,
                enabled = !actions.busy,
            )
            if (mismatch) MessageBox(KidAccountTexts.MISMATCH, MessageKind.ERROR)
        }
        if (!creating) {
            GroupedList {
                CheckRow(KidAccountTexts.CHANGES_DEVICES, checked = logoutDevices, enabled = !actions.busy) {
                    logoutDevices = it
                }
            }
            SectionNote(KidAccountTexts.changesDevicesDetail(kid.displayName))
        }
        ActionMessages(actions)
        BigButton(
            text = when {
                actions.busy -> "Se salvează…"
                creating -> "Fă contul"
                else -> "Schimbă parola"
            },
            enabled = ready && !actions.busy,
            onClick = {
                val typedName = username.takeIf { creating }
                onSave(typedName, password, logoutDevices) {
                    username = ""
                    password = ""
                    again = ""
                    logoutDevices = false
                }
            },
        )
        SectionTitle("Pe telefonul copilului")
        InfoCard { Bullets(KidAccountTexts.installSteps(kid.displayName)) }
    }
}

private const val MIN_USERNAME = 3
