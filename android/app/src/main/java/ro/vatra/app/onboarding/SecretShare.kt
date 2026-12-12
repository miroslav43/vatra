package ro.vatra.app.onboarding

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
import ro.vatra.sensors.share.ShareActivity

private const val TAG = "VatraSecret"

/* Copiere și trimitere pentru ce nu trebuie să rămână la vedere: codul de recuperare. Textul nu se loghează. */

/** Copiază [text], marcat ca sensibil (Android 13+ nu îl arată în previzualizarea clipboardului). */
internal fun copySecret(context: Context, label: String, text: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    return true
}

/** Deschide „Trimite prin…”, fără „Verifică cu Vatra” în listă: textul ar pleca la verificarea mesajelor. */
internal fun shareSecret(context: Context, text: String, chooserTitle: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    val chooser = Intent.createChooser(send, chooserTitle)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
    return try {
        context.startActivity(chooser)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nicio aplicație pentru ACTION_SEND (${e.javaClass.simpleName})")
        false
    }
}
