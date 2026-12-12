package ro.vatra.core.push

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp

/**
 * Firebase folosit defensiv: fără app/google-services.json, FirebaseApp nu se inițializează, iar
 * aplicația merge pe polling (inbox la 3 s cât ecranul e deschis). Verificați [isAvailable] înainte de
 * orice apel FirebaseMessaging.getInstance().
 */
object Push {
    private const val TAG = "VatraPush"

    fun isAvailable(context: Context): Boolean = try {
        FirebaseApp.getApps(context).isNotEmpty()
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Firebase indisponibil; rămânem pe polling (${e.javaClass.simpleName})")
        false
    }
}
