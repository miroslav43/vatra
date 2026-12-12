package ro.vatra.ui.minor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import ro.vatra.core.model.MyProfileResponse
import ro.vatra.core.model.ProfileReply
import ro.vatra.ui.kids.ActionMessages
import ro.vatra.ui.kids.Bullets
import ro.vatra.ui.kids.ItemRow
import ro.vatra.ui.kids.ProfileContent
import ro.vatra.ui.kids.kidCall
import ro.vatra.ui.kids.rememberKidActions
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

private const val REPLY_MAX_LENGTH = 300
private const val TIER_WITH_PROFILE = 3

/**
 * „Ce știe Vatra despre mine” (`GET /me/kid/profile`): explicația pentru treapta copilului, iar la treapta 3
 * și profilul întreg, același pe care îl vede tutorele, cu un răspuns al copilului.
 */
@Composable
fun KidAboutScreen(nav: NavController) {
    var mine by remember { mutableStateOf<MyProfileResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("ce știe Vatra despre mine") { myProfile() }) {
            is UiResult.Ok -> {
                mine = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LaunchedEffect(Unit) { reload() }

    VatraScreen(title = "Ce știe Vatra despre mine", onBack = { nav.popBackStack() }) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        val current = mine
        if (current == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (current.explanation.isNotEmpty()) InfoCard { Bullets(current.explanation) }
        val profile = current.profile
        if (profile != null) {
            Text("Profilul tău, așa cum îl vede tutorele", style = MaterialTheme.typography.titleLarge)
            ProfileContent(profile)
            if (profile.suggestions.isNotEmpty()) {
                InfoCard {
                    Text("Canale propuse tutorelui", style = MaterialTheme.typography.titleLarge)
                    profile.suggestions.forEach { ItemRow(it.item) }
                }
            }
            ReplyCard(sent = profile.kidReply, reload = reload)
        } else if (current.tier >= TIER_WITH_PROFILE) {
            Text("Încă nu e un profil. Se face o dată pe săptămână.", style = MaterialTheme.typography.bodyLarge)
        }
        KidNoticeContent(current.tier)
    }
}

/** „Nu e așa” sau „Da, e adevărat”, cu vorbele copilului. Răspunsul îl vede tutorele, lângă profil. */
@Composable
private fun ReplyCard(sent: String?, reload: suspend () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val actions = rememberKidActions(reload)
    InfoCard {
        Text("Ce crezi despre profil?", style = MaterialTheme.typography.titleLarge)
        if (sent != null) Text("Ai răspuns: „$sent”", style = MaterialTheme.typography.bodyLarge)
        Text("Dacă ceva nu e adevărat, spune. Răspunsul îl vede tutorele.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(REPLY_MAX_LENGTH) },
            label = { Text("Răspunsul tău") },
            minLines = 2,
            enabled = !actions.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        ActionMessages(actions)
        BigButton(
            text = if (actions.busy) "Se trimite…" else "Trimite",
            enabled = text.isNotBlank() && !actions.busy,
            onClick = {
                val reply = text.trim()
                actions.run("Am trimis răspunsul.", { kidCall("răspunsul la profil") { replyToProfile(ProfileReply(reply)) } }) {
                    text = ""
                }
            },
        )
    }
}
