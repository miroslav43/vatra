package ro.vatra.core.push

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.model.PushTokenRequest
import ro.vatra.core.net.Net
import java.io.IOException

/**
 * Înregistrarea tokenului FCM la server (`POST /devices/push-token`), doar dacă există sesiune și
 * Firebase e inițializat. Fără Firebase, aplicația rămâne pe polling. Tokenul nu se loghează.
 */
object PushRegistration {

    private const val TAG = "VatraPush"

    /** Scop la nivel de proces, pentru înregistrări care nu țin de un ecran (onNewToken, pornire). */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Înregistrarea tokenului FCM a eșuat (${e.javaClass.simpleName})")
        },
    )

    /** Cere tokenul curent de la Firebase și îl trimite la server. @return true dacă a reușit. */
    suspend fun registerCurrentToken(context: Context): Boolean {
        if (!Push.isAvailable(context)) {
            Log.i(TAG, "Firebase indisponibil; rămânem pe polling")
            return false
        }
        val token = try {
            FirebaseMessaging.getInstance().token.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Task-ul Firebase poate eșua cu orice excepție (SERVICE_NOT_AVAILABLE, ExecutionException…).
            Log.w(TAG, "Tokenul FCM nu poate fi obținut (${e.javaClass.simpleName})")
            return false
        }
        return register(token)
    }

    /** Trimite un token anume (din onNewToken). @return true dacă serverul l-a primit. */
    suspend fun register(token: String): Boolean {
        if (Session.token() == null) {
            Log.i(TAG, "Fără sesiune; tokenul se trimite după codul de invitație")
            return false
        }
        return try {
            Net.api().registerPushToken(PushTokenRequest(token))
            Log.i(TAG, "Token FCM înregistrat")
            true
        } catch (e: HttpException) {
            Log.w(TAG, "Serverul a refuzat tokenul FCM: HTTP ${e.code()}")
            false
        } catch (e: IOException) {
            Log.w(TAG, "Tokenul FCM nu a ajuns la server (${e.javaClass.simpleName})")
            false
        } catch (e: SerializationException) {
            Log.w(TAG, "Răspuns necunoscut la tokenul FCM (${e.javaClass.simpleName})")
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Token FCM invalid (${e.javaClass.simpleName})")
            false
        }
    }

    /** Pornește înregistrarea fără să aștepte (pentru servicii și pornirea aplicației). */
    fun registerInBackground(context: Context, token: String? = null) {
        val appContext = context.applicationContext
        scope.launch {
            if (token != null) register(token) else registerCurrentToken(appContext)
        }
    }
}
