package ro.vatra.sensors.share.ondevice

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.checkPrefs: DataStore<Preferences> by preferencesDataStore(name = "vatra_check")

/**
 * Setarea „Verific mesajele doar pe telefon” (implicit oprită, ca demo-ul cu AI să rămână la fel).
 * Pornită: mesajele partajate nu mai merg la `POST /companion/check`, ci doar la [OnDeviceAnalyzer].
 *
 * Stă într-un DataStore separat de sesiune: e o alegere a telefonului, nu a contului, și nu pleacă la server.
 * Dacă alegerea nu poate fi citită, se presupune „pornită”: mai bine o verificare mai simplă decât un text
 * trimis împotriva alegerii omului.
 */
object OnDeviceSetting {

    private const val TAG = "VatraOnDevice"
    private val KEY = booleanPreferencesKey("check_on_device_only")

    fun flow(context: Context): Flow<Boolean> =
        context.applicationContext.checkPrefs.data
            .catch { error ->
                if (error !is IOException) throw error
                Log.e(TAG, "Setarea de verificare nu poate fi citită; rămân doar pe telefon", error)
                emit(preferencesOf(KEY to true))
            }
            .map { it[KEY] ?: false }
            .distinctUntilChanged()

    suspend fun enabled(context: Context): Boolean = flow(context).first()

    /** @throws IOException dacă alegerea nu poate fi salvată. */
    suspend fun set(context: Context, enabled: Boolean) {
        context.applicationContext.checkPrefs.edit { it[KEY] = enabled }
    }
}
