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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.core.model.CreateInviteRequest
import ro.vatra.core.model.InviteOut
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.sensors.share.ShareActivity
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraInvite"
private const val HTTP_FORBIDDEN = 403

/** Rolurile care se pot invita, cu explicația pe înțeles. */
private val INVITE_ROLES: List<Pair<Role, String>> = listOf(
    Role.ELDER to "Primește avertizări la apeluri și mesaje și are butonul „Ajutor acum”.",
    Role.MINOR to "Are scutul pentru site-urile de pariuri și pentru adulți.",
    Role.ADULT to "Poate ajuta pe ceilalți și poate invita alți membri.",
)

/**
 * „Invită pe cineva” (doar pentru un ADULT): rolul + numele → `POST /families/{id}/invites` → codul
 * mare, cu „Trimite codul” (ACTION_SEND) și „Copiază codul”. Codul nu se loghează.
 */
@Composable
fun InviteSection(familyId: String, startOpen: Boolean = false, onInvited: () -> Unit = {}) {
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
        !open -> BigButton(text = "Invită pe cineva", onClick = { open = true })
        else -> InviteForm(
            role = role,
            name = name,
            creating = creating,
            error = error,
            onRole = { role = it; error = null },
            onName = { name = it.take(NAME_MAX_LENGTH); error = null },
            onCancel = { reset(); open = false },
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
    onCreate: () -> Unit,
) {
    InfoCard {
        Text("Pe cine inviți?", style = MaterialTheme.typography.titleLarge)
        Column(modifier = Modifier.selectableGroup()) {
            INVITE_ROLES.forEach { (option, help) ->
                RoleOption(label = roleLabel(option), help = help, selected = role == option, onSelect = { onRole(option) })
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text("Numele lui sau al ei") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (creating) {
            LoadingBlock("Fac codul…")
        } else {
            BigButton(text = "Fă codul de invitație", onClick = onCreate, enabled = role != null && name.isNotBlank())
            SecondaryButton(text = "Renunț", onClick = onCancel)
        }
    }
}

@Composable
private fun RoleOption(label: String, help: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VatraDimens.ButtonHeight)
            .selectable(selected = selected, role = SemanticsRole.RadioButton, onClick = onSelect),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(help, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun InviteCodeCard(invite: InviteOut, onAnother: () -> Unit) {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    InfoCard {
        Text("Codul pentru ${invite.displayName}", style = MaterialTheme.typography.titleLarge)
        Text(
            spacedCode(invite.code),
            style = MaterialTheme.typography.displaySmall,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "Codul se introduce o singură dată, pe telefonul ${RomanianNames.genitive(invite.displayName)}. " +
                "Merge $INVITE_VALID_DAYS zile.",
            style = MaterialTheme.typography.bodyLarge,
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

private fun shareCode(context: Context, code: String): Boolean {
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
private fun copyCode(context: Context, code: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("Cod Vatra", code)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    return true
}
