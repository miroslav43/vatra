package ro.vatra.ui.minor

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.core.model.MyProfileResponse
import ro.vatra.core.model.ProfileReply
import ro.vatra.ui.kids.ActionMessages
import ro.vatra.ui.kids.ItemRow
import ro.vatra.ui.kids.KidAgentTexts
import ro.vatra.ui.kids.ProfileContent
import ro.vatra.ui.kids.kidCall
import ro.vatra.ui.kids.rememberKidActions
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField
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
    var guardians by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("ce știe Vatra despre mine") { myProfile() }) {
            is UiResult.Ok -> {
                mine = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
        // Cine îi sunt tutorii; dacă nu merge, restul ecranului rămâne la fel.
        (kidCall("tutorii mei") { policy() } as? UiResult.Ok)?.let { guardians = it.value.guardians }
    }
    LaunchedEffect(Unit) { reload() }

    KidAboutContent(mine, error, onBack = { nav.popBackStack() }, reload = reload, guardians = guardians)
}

@Composable
fun KidAboutContent(
    current: MyProfileResponse?,
    error: String?,
    onBack: () -> Unit,
    reload: suspend () -> Unit,
    guardians: List<String> = emptyList(),
) {
    VatraScreen(title = "Ce știe Vatra despre mine", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (current == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (current.explanation.isNotEmpty()) InfoCard { Bullets(current.explanation) }
        if (guardians.isNotEmpty()) GuardiansCard(guardians)
        val profile = current.profile
        if (profile != null) {
            SectionTitle("Profilul tău, așa cum îl vede tutorele")
            ProfileContent(profile, forKid = true)
            if (profile.suggestions.isNotEmpty()) {
                SectionTitle("Canale propuse tutorelui")
                InfoCard { profile.suggestions.forEach { ItemRow(it.item) } }
            }
            ReplyCard(sent = profile.kidReply, reload = reload)
        } else if (current.tier >= TIER_WITH_PROFILE) {
            EmptyState(R.drawable.ic_visibility, "Încă nu e un profil", KidAgentTexts.WHEN_MADE)
        }
        KidNoticeContent(current.tier)
    }
}

/** Cine îi vede zona: tutorii, pe nume. Doar ei, nu toată familia. */
@Composable
private fun GuardiansCard(guardians: List<String>) {
    SectionTitle("Cine îți vede zona")
    InfoCard {
        val who = if (guardians.size == 1) {
            "Tutorele tău e ${guardians.single()}."
        } else {
            "Tutorii tăi sunt ${guardians.joinToString(", ")}."
        }
        Text(who, style = MaterialTheme.typography.titleMedium)
        SecondaryText(
            "Doar ei văd ce scrie aici, ceilalți din familie nu.",
        )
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
        SecondaryText("Dacă ceva nu e adevărat, spune. Răspunsul îl vede tutorele.")
        VatraField(
            value = text,
            onValueChange = { text = it.take(REPLY_MAX_LENGTH) },
            label = "Răspunsul tău",
            minLines = 2,
            enabled = !actions.busy,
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
