package ro.vatra.ui.dns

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ro.vatra.sensors.share.ShareActivity
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Expandable
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionTitle

private const val TAG = "VatraDns"

/** Adresa DoH, arătată o singură dată, cu „Copiază adresa” și „Trimite adresa”. Nu se loghează. */
@Composable
internal fun AddressCard(url: String) {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    InfoCard {
        Text("Adresa ta", style = MaterialTheme.typography.titleLarge)
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
            SelectionContainer {
                Text(
                    url,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                )
            }
        }
        Text(
            "Adresa se vede doar acum. Pune aceeași adresă pe toate laptopurile tale: o adresă nouă o oprește pe cea veche.",
            style = MaterialTheme.typography.bodyMedium,
        )
        BigButton(text = "Copiază adresa", onClick = {
            notice = if (copyAddress(context, url)) "Am copiat adresa." else "Nu am putut copia adresa."
        })
        SecondaryButton(text = "Trimite adresa", onClick = {
            notice = if (shareAddress(context, url)) null else "Telefonul nu are o aplicație prin care să trimită adresa."
        })
        notice?.let { MessageBox(it, MessageKind.INFO) }
    }
}

/** Pașii scurți pentru Chrome/Edge și Firefox (DNS securizat, furnizor personalizat). */
@Composable
internal fun BrowserSteps() {
    SectionTitle("Cum o pui în browser")
    Expandable("Chrome sau Edge") {
        NumberedSteps(
            "Setări → „Confidențialitate și securitate” → „Securitate” " +
                "(în Edge: „Confidențialitate, căutare și servicii” → „Securitate”).",
            "Pornește „Folosește DNS securizat” și alege „Personalizat” (în Edge: „Alege un furnizor de servicii”).",
            "Lipește adresa.",
        )
    }
    Expandable("Firefox") {
        NumberedSteps(
            "Setări → „Confidențialitate și securitate” → „DNS prin HTTPS”.",
            "Alege „Protecție maximă”, apoi furnizorul „Personalizat”.",
            "Lipește adresa.",
        )
    }
}

@Composable
private fun NumberedSteps(vararg steps: String) {
    steps.forEachIndexed { index, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${index + 1}.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(step, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
    }
}

private fun shareAddress(context: Context, url: String): Boolean {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "Adresa mea Vatra pentru DNS securizat (Chrome, Edge, Firefox): $url")
    // Fără „Verifică cu Vatra” în listă: adresa ar pleca la verificarea mesajelor, nu spre laptop.
    val chooser = Intent.createChooser(send, "Trimite adresa")
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
    return try {
        context.startActivity(chooser)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nicio aplicație pentru ACTION_SEND (${e.javaClass.simpleName})")
        false
    }
}

/** Copiază adresa, marcată ca sensibilă (Android 13+ nu o arată în previzualizare). */
private fun copyAddress(context: Context, url: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("Adresă Vatra", url)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    return true
}
