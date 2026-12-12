package ro.vatra.app.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.VatraScreen

/**
 * Codul de recuperare cât se arată omului. Stă doar în memorie, ca să supraviețuiască rotirii ecranului: nu intră
 * în `rememberSaveable`, nu se scrie pe disc și nu ajunge în log. Se șterge când omul a spus „L-am notat”.
 */
internal object ShownRecoveryCode {
    @Volatile
    var value: String? = null
}

private const val CODE_LABEL = "Cod de recuperare Vatra"

/**
 * Codul de recuperare, mare, cu „Copiază” și „Trimite-mi-l”. „Mai departe” se aprinde abia după bifa „L-am notat”.
 * Se arată o singură dată: după crearea contului, după schimbarea parolei, după un cod nou, după recuperare.
 */
@Composable
fun RecoveryCodeStep(code: String, onDone: () -> Unit, intro: String = RECOVERY_INTRO) {
    val context = LocalContext.current
    var noted by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    RecoveryCodeContent(
        code = code,
        intro = intro,
        noted = noted,
        notice = notice,
        onNoted = { noted = it },
        onCopy = {
            notice = if (copySecret(context, CODE_LABEL, code)) "Am copiat codul." else "Nu am putut copia codul."
        },
        onShare = {
            val text = "Codul meu de recuperare din Vatra: $code. Fără el și fără parolă nu pot intra în cont."
            val sent = shareSecret(context, text, "Trimite-mi codul")
            notice = if (sent) null else "Telefonul nu are o aplicație prin care să-l trimită."
        },
        onDone = {
            ShownRecoveryCode.value = null
            onDone()
        },
    )
}

internal const val RECOVERY_INTRO =
    "Dacă îți pierzi telefonul sau uiți parola, cu acest cod îți faci altă parolă și intri din nou în cont."

@Composable
fun RecoveryCodeContent(
    code: String,
    intro: String,
    noted: Boolean,
    notice: String?,
    onNoted: (Boolean) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDone: () -> Unit,
) {
    VatraScreen(title = "Codul tău de recuperare") {
        Text(intro, style = MaterialTheme.typography.bodyLarge)
        InfoCard {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                Text(
                    code,
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp, horizontal = 8.dp)
                        // TalkBack îl citește caracter cu caracter, ca să se poată nota
                        .semantics { contentDescription = code.filter { it != '-' }.toList().joinToString(" ") },
                )
            }
        }
        MessageBox(
            "Se arată o singură dată. Fără el și fără parolă nu mai poți intra în cont. " +
                "Scrie-l pe hârtie sau trimite-l undeva unde îl găsești. Nu-l da nimănui.",
            MessageKind.INFO,
        )
        SecondaryButton(text = "Copiază", onClick = onCopy)
        SecondaryButton(text = "Trimite-mi-l", onClick = onShare)
        notice?.let { MessageBox(it, MessageKind.INFO) }
        TickRow("L-am notat într-un loc sigur", checked = noted, onChange = onNoted)
        BigButton(text = "Mai departe", onClick = onDone, enabled = noted)
    }
}
