package ro.vatra.ui.family

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.model.CreateInviteRequest
import ro.vatra.core.model.InviteOut
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.sensors.share.ShareActivity
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Choice
import ro.vatra.ui.theme.ChoiceGroup
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraInvite"
private const val HTTP_FORBIDDEN = 403

/** Rolurile care se pot invita, cu explicația pe înțeles. Un copil nu se invită: se adaugă din „Copiii mei”. */
private val INVITE_ROLES: List<Choice<Role>> = listOf(
    Choice(Role.ELDER, roleLabel(Role.ELDER), "Primește avertizări la apeluri și mesaje și are butonul „Ajutor acum”."),
    Choice(Role.ADULT, roleLabel(Role.ADULT), "Poate ajuta pe ceilalți și poate invita alți membri."),
)

/**
 * „Invită pe cineva” (doar pentru un ADULT): rolul + numele → `POST /families/{id}/invites` → codul
 * mare, cu „Trimite codul” (ACTION_SEND) și „Copiază codul”. Codul nu se loghează.
 * [onKids]: un rând „Pentru un copil, folosește «Copiii mei»”, care duce la „Copiii mei”; fără el, rândul nu apare.
 */
@Composable
fun InviteSection(
    familyId: String,
    startOpen: Boolean = false,
    onInvited: () -> Unit = {},
    onKids: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(startOpen) }
    var role by rememberSaveable { mutableStateOf<Role?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var invite by remember { mutableStateOf<InviteOut?>(null) }

    val reset: () -> Unit = {
        invite = null
        role = null
        name = ""
        error = null
    }
    val current = invite
    when {
        current != null -> InviteCodeCard(current, onAnother = reset)
        !open -> GroupedList {
            ListRow(
                title = "Invită pe cineva",
                detail = "Faci un cod, iar omul îl scrie pe telefonul lui",
                onClick = { open = true },
                leading = { IconTile(R.drawable.ic_person_add) },
            )
        }
        else -> InviteForm(
            role = role,
            name = name,
            creating = creating,
            error = error,
            onRole = { role = it; error = null },
            onName = { name = it.take(NAME_MAX_LENGTH); error = null },
            onCancel = { reset(); open = false },
            onKids = onKids,
            onCreate = {
                val chosen = role
                if (chosen != null && !creating) {
                    scope.launch {
                        creating = true
                        val body = CreateInviteRequest(role = chosen, displayName = name.trim())
                        when (val result = uiCall(TAG, "invitația") { Net.api().createInvite(familyId, body) }) {
                            is UiResult.Ok -> {
                                invite = result.value
                                onInvited()
                            }
                            is UiResult.Error -> error = if (result.httpCode == HTTP_FORBIDDEN) {
                                "Doar un adult din familie poate invita pe cineva."
                            } else {
                                result.message
                            }
                        }
                        creating = false
                    }
                }
            },
        )
    }
}

@Composable
private fun InviteForm(
    role: Role?,
    name: String,
    creating: Boolean,
    error: String?,
    onRole: (Role) -> Unit,
    onName: (String) -> Unit,
    onCancel: () -> Unit,
    onKids: (() -> Unit)?,
    onCreate: () -> Unit,
) {
    SectionTitle("Pe cine inviți?")
    ChoiceGroup(INVITE_ROLES, selected = role, onSelect = onRole)
    if (onKids != null) {
        GroupedList {
            ListRow(
                title = "Pentru un copil, folosește „Copiii mei”",
                detail = "Copilul își primește acolo contul și zona lui",
                onClick = onKids,
                leading = { IconTile(R.drawable.ic_face) },
            )
        }
    }
    VatraField(
        value = name,
        onValueChange = onName,
        label = "Numele lui sau al ei",
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    error?.let { MessageBox(it, MessageKind.ERROR) }
    if (creating) {
        LoadingBlock("Fac codul…")
    } else {
        BigButton(text = "Fă codul de invitație", onClick = onCreate, enabled = role != null && name.isNotBlank())
        SmallLink("Renunț", onClick = onCancel)
    }
}

@Composable
internal fun InviteCodeCard(invite: InviteOut, onAnother: () -> Unit) {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    InfoCard {
        Text(
            "Codul pentru ${invite.displayName}",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
            Text(
                spacedCode(invite.code),
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp, horizontal = 8.dp)
                    // TalkBack îl citește literă cu literă, ca să se poată dicta
                    .semantics { contentDescription = invite.code.toList().joinToString(" ") },
            )
        }
        SecondaryText(
            "Se scrie o singură dată, pe telefonul ${RomanianNames.genitive(invite.displayName)}. Merge $INVITE_VALID_DAYS zile.",
        )
        BigButton(text = "Trimite codul", onClick = {
            notice = if (shareCode(context, invite.code)) null else "Telefonul nu are o aplicație prin care să trimită codul."
        })
        SecondaryButton(text = "Copiază codul", onClick = {
            notice = if (copyCode(context, invite.code)) "Am copiat codul." else "Nu am putut copia codul."
        })
        notice?.let { MessageBox(it, MessageKind.INFO) }
        SmallLink("Invită pe altcineva", onClick = onAnother)
    }
}

internal fun shareCode(context: Context, code: String): Boolean {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, inviteShareText(code))
    // Fără „Verifică cu Vatra” în listă: codul ar pleca la verificarea mesajelor, nu la om.
    val chooser = Intent.createChooser(send, "Trimite codul")
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
    return try {
        context.startActivity(chooser)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nicio aplicație pentru ACTION_SEND (${e.javaClass.simpleName})")
        false
    }
}

/** Copiază codul, marcat ca sensibil (Android 13+ nu îl arată în previzualizare). */
internal fun copyCode(context: Context, code: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("Cod Vatra", code)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    return true
}
