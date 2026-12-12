package ro.vatra.ui.check

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.core.model.CHECK_TEXT_MAX_LENGTH
import ro.vatra.sensors.share.ShareActivity
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

private const val CLIPBOARD_EMPTY = "Nu e niciun text copiat. Ține apăsat pe mesaj și alege „Copiază”."

/**
 * „Verifică un mesaj” din aplicație: text lipit sau o captură. Deschide [ShareActivity] cu același ACTION_SEND
 * ca la „Partajează”, deci verificarea, citirea pozei pe telefon și varianta fără rețea sunt aceleași.
 * Clipboardul se citește doar când omul apasă „Lipește”.
 */
@Composable
fun CheckMessageScreen(nav: NavController) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) context.startActivity(checkImageIntent(context, uri))
    }
    CheckMessageContent(
        text = text,
        notice = notice,
        onTextChange = { text = it.take(CHECK_TEXT_MAX_LENGTH); notice = null },
        onPaste = {
            val copied = clipboardText(context)
            if (copied.isNullOrBlank()) notice = CLIPBOARD_EMPTY else { text = copied.take(CHECK_TEXT_MAX_LENGTH); notice = null }
        },
        onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onCheck = { context.startActivity(checkTextIntent(context, text.trim())) },
        onBack = { nav.popBackStack() },
    )
}

@Composable
fun CheckMessageContent(
    text: String,
    notice: String?,
    onTextChange: (String) -> Unit,
    onPaste: () -> Unit,
    onPickImage: () -> Unit,
    onCheck: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Verifică un mesaj", onBack = onBack) {
        Text("Ai primit ceva ciudat? Îți spun dacă pare o înșelătorie.", style = MaterialTheme.typography.bodyLarge)
        InfoCard {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                placeholder = { Text("Lipește mesajul aici") },
                textStyle = MaterialTheme.typography.bodyLarge,
                minLines = 5,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
            )
            SecondaryButton("Lipește", onClick = onPaste, icon = R.drawable.ic_content_paste)
        }
        notice?.let { MessageBox(it) }
        BigButton("Verifică", onClick = onCheck, enabled = text.isNotBlank())
        SecondaryButton("Alege o captură de ecran", onClick = onPickImage, icon = R.drawable.ic_image)
        Text(
            "Familia nu află ce scrie în mesaj.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun clipboardText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)
        ?.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(context)?.toString()

private fun checkTextIntent(context: Context, text: String): Intent =
    Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

private fun checkImageIntent(context: Context, image: Uri): Intent =
    Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, image)
