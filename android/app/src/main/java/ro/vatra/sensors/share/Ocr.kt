package ro.vatra.sensors.share

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Textul dintr-o captură de ecran, extras cu ML Kit (modelul latin, inclus în APK), DOAR pe telefon.
 * Imaginea nu pleacă de pe telefon și nu se salvează; la server ajunge numai textul extras.
 * Nici imaginea, nici textul nu se loghează.
 */
object Ocr {

    /**
     * @return textul găsit (poate fi gol, dacă imaginea nu are text).
     * @throws java.io.IOException dacă imaginea nu poate fi citită din [uri].
     * @throws com.google.mlkit.common.MlKitException dacă recunoașterea eșuează.
     */
    suspend fun extractText(context: Context, uri: Uri): String {
        val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            recognizer.process(image).await().text
        } finally {
            recognizer.close()
        }
    }
}
