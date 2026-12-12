package ro.vatra.sensors.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import ro.vatra.core.Session
import ro.vatra.core.model.PersonRef

/**
 * Primul om de sprijin (în ordinea de prioritate de la server) și apelul către el.
 * Apelul se face cu ACTION_DIAL: se deschide aplicația Telefon cu numărul scris, iar omul apasă singur.
 * Numărul vine din Session (doar pe telefon) și nu se loghează.
 */
object HelperActions {

    private const val TAG = "VatraHelper"

    suspend fun firstHelper(): PersonRef? = Session.helpers().firstOrNull()

    /** Deschide aplicația Telefon cu numărul primului om de sprijin; fără număr salvat, o deschide goală. */
    suspend fun dialFirstHelper(context: Context): Boolean {
        val phone = firstHelper()?.let { Session.phone(it.id) }
        return dial(context, phone)
    }

    fun dial(context: Context, phone: String?): Boolean {
        val intent = if (phone.isNullOrBlank()) {
            Intent(Intent.ACTION_DIAL)
        } else {
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
        }
        // Din servicii (overlay, notificare) nu avem o activitate: trebuie un task nou.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Nu există o aplicație de telefon pentru ACTION_DIAL")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Sistemul nu a permis deschiderea aplicației de telefon")
            false
        }
    }
}
