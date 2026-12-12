package ro.vatra.sensors.share

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.withTimeoutOrNull
import ro.vatra.core.Session
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.model.LookupRequest
import ro.vatra.core.model.LookupResponse
import ro.vatra.core.model.Role
import ro.vatra.sensors.share.ondevice.OnDeviceSetting
import ro.vatra.ui.kids.ActionMessages
import ro.vatra.ui.kids.LookupPanel
import ro.vatra.ui.kids.kidCall
import ro.vatra.ui.kids.loadKids
import ro.vatra.ui.kids.rememberKidActions
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraDimens

/** Cât așteaptă „Partajează” lista copiilor; fără răspuns, mesajul se verifică la fel ca până acum. */
private const val KIDS_TIMEOUT_MS = 4_000L

/**
 * Primul link YouTube din text. Gazda trebuie să fie chiar YouTube: „youtube.com.altceva.ro” sau o cale care
 * doar conține „youtube.com” nu se potrivesc, nici un link YouTube ascuns în parametrii altui site.
 */
private val YOUTUBE_LINK = Regex(
    """(?<![^\s("„<])(?:https?://)?(?:www\.|m\.|music\.)?(?:youtube\.com|youtu\.be)/[^\s<>"]+""",
    RegexOption.IGNORE_CASE,
)

internal fun youTubeLink(text: String): String? =
    YOUTUBE_LINK.find(text)?.value?.trimEnd('.', ',', ';', '!', ')', '”')

/** Titlul, cum îl pune lângă link aplicația YouTube („Urmărește „…” pe YouTube”) sau un browser („… - YouTube”). */
private val YOUTUBE_TITLE = Regex(
    """(?:[^"„“\n]{0,24}["„“].{1,120}["”“] (?:on|pe) YouTube|.{1,120} [-–|] YouTube)[.:]?""",
    RegexOption.IGNORE_CASE,
)

/** Textul e doar linkul, eventual cu titlul lui. Orice altceva în jur e un mesaj: se verifică întâi. */
internal fun isOnlyYouTubeLink(text: String): Boolean {
    val link = YOUTUBE_LINK.find(text) ?: return false
    val rest = text.removeRange(link.range).trim()
    return rest.isEmpty() || YOUTUBE_TITLE.matches(rest)
}

/**
 * Starea „Aprobă pentru …”, sau null când se aplică verificarea obișnuită: nu e link YouTube, omul nu e adult,
 * nu e tutorele nimănui ori serverul nu răspunde. Spre server pleacă aici doar `GET /kids`, fără mesaj.
 */
internal suspend fun approvalFor(context: Context, input: ShareInput?): ShareUiState.ForKids? {
    val link = (input as? ShareInput.Text)?.let { youTubeLink(it.text) } ?: return null
    if (Session.token() == null || Session.member()?.role != Role.ADULT) return null
    val result: UiResult<KidsResponse>? = withTimeoutOrNull(KIDS_TIMEOUT_MS) { loadKids() }
    val kids = (result as? UiResult.Ok)?.value?.kids.orEmpty()
    if (kids.isEmpty()) return null
    return ShareUiState.ForKids(link, kids, askFirst = OnDeviceSetting.enabled(context))
}

/**
 * Un link YouTube partajat de un tutore: ce video e, doar el sau tot canalul, tema și pentru care copil.
 * Cu „Verific mesajele doar pe telefon” pornită ([ShareUiState.ForKids.askFirst]), linkul pleacă abia după o
 * apăsare. „Verifică mesajul” duce la verificarea antifraudă.
 */
@Composable
internal fun ShareForKidsScreen(state: ShareUiState.ForKids, onCheckMessage: () -> Unit, onClose: () -> Unit) {
    var search by rememberSaveable { mutableStateOf(!state.askFirst) }
    var found by remember { mutableStateOf<LookupResponse?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var approvedFor by remember { mutableStateOf(emptySet<Pair<String, String>>()) }
    val actions = rememberKidActions()

    LaunchedEffect(search) {
        if (!search || found != null) return@LaunchedEffect
        failed = null
        when (val result = kidCall("linkul partajat") { lookup(LookupRequest(state.link)) }) {
            is UiResult.Ok -> found = result.value
            is UiResult.Error -> {
                failed = result.message
                search = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text(approveLabel(state.kids), style = MaterialTheme.typography.headlineMedium)
        val current = found
        when {
            current != null -> LookupPanel(current) { target, topic ->
                Text("Uită-te și tu înainte: Vatra nu știe dacă un video e potrivit.", style = MaterialTheme.typography.bodyMedium)
                ActionMessages(actions)
                state.kids.forEach { kid ->
                    val done = (kid.id to target.target) in approvedFor
                    PrimaryBigButton(
                        label = if (done) "Aprobat pentru ${kid.displayName}" else "Aprobă pentru ${kid.displayName}",
                        enabled = !done && !actions.busy,
                        onClick = {
                            actions.run("Am aprobat pentru ${kid.displayName}.", {
                                kidCall("aprobarea") { approve(kid.id, ApprovalCreate(target.kind, target.target, topic = topic)) }
                            }) { approvedFor = approvedFor + (kid.id to target.target) }
                        },
                    )
                }
            }
            search -> LoadingBlock("Caut video-ul…")
            else -> {
                Text(failed ?: "Ai partajat un link YouTube.", style = MaterialTheme.typography.bodyLarge)
                PrimaryBigButton(
                    label = if (failed == null) "Arată ce e la link" else "Încearcă din nou",
                    onClick = { search = true },
                )
            }
        }
        SecondaryBigButton(label = "Verifică mesajul", onClick = onCheckMessage)
        SecondaryBigButton(label = "Închide", onClick = onClose)
    }
}

/** „Aprobă pentru Andrei”, „… Andrei sau Ana”, „… Andrei, Ana sau Luca”. */
internal fun approveLabel(kids: List<KidOut>): String {
    val all = kids.map { it.displayName }
    return "Aprobă pentru " + if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " sau " + all.last()
}
