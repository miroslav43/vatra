package ro.vatra.core

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import ro.vatra.app.VatraApp
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.FamilyOut
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.PersonRef
import ro.vatra.core.net.Net
import java.io.IOException

private val Context.sessionStore: DataStore<Preferences> by preferencesDataStore(name = "vatra_session")

/**
 * Sesiunea telefonului, peste DataStore: tokenul dispozitivului, membrul, familia, oamenii de sprijin,
 * cei sprijiniți și numerele de telefon ale contactelor de încredere.
 *
 * Numerele de telefon stau DOAR aici, pe telefon; nu pleacă niciodată la server (00-MASTER §1, pct. 6).
 * Datele sunt excluse din backup (res/xml/data_extraction_rules.xml).
 */
object Session {

    private const val TAG = "VatraSession"
    private val KEY_TOKEN = stringPreferencesKey("device_token")
    private val KEY_MEMBER = stringPreferencesKey("member")
    private val KEY_FAMILY = stringPreferencesKey("family")
    private val KEY_HELPERS = stringPreferencesKey("helpers")
    private val KEY_SUPPORTED = stringPreferencesKey("supported")
    private const val PHONE_PREFIX = "phone_"
    private val PHONE_ALLOWED = Regex("""^\+?[0-9 ()\-]{3,24}$""")
    private const val PHONE_MIN_DIGITS = 3
    private const val PHONE_MAX_DIGITS = 15

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var tokenLoaded = false

    private val store: DataStore<Preferences>
        get() = VatraApp.instance.sessionStore

    private val data: Flow<Preferences>
        get() = store.data.catch { error ->
            if (error is IOException) {
                Log.e(TAG, "DataStore nu poate fi citit; folosesc o sesiune goală", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }

    /** Tokenul curent; emite null după [clear]. */
    val tokenFlow: Flow<String?>
        get() = data.map { it[KEY_TOKEN] }.distinctUntilChanged()

    /** Salvează tot răspunsul de la `POST /invites/{code}/accept`. */
    suspend fun save(accept: AcceptResponse) {
        store.edit { prefs ->
            prefs[KEY_TOKEN] = accept.deviceToken
            prefs[KEY_MEMBER] = Net.json.encodeToString(MemberOut.serializer(), accept.member)
            prefs[KEY_FAMILY] = Net.json.encodeToString(FamilyOut.serializer(), accept.family)
            prefs[KEY_HELPERS] = Net.json.encodeToString(PERSON_LIST, accept.helpers)
            prefs[KEY_SUPPORTED] = Net.json.encodeToString(PERSON_LIST, accept.supported)
        }
        cachedToken = accept.deviceToken
        tokenLoaded = true
    }

    suspend fun token(): String? = data.first()[KEY_TOKEN].also {
        cachedToken = it
        tokenLoaded = true
    }

    suspend fun member(): MemberOut? = decode(KEY_MEMBER, MemberOut.serializer())

    suspend fun family(): FamilyOut? = decode(KEY_FAMILY, FamilyOut.serializer())

    /** Oamenii mei de sprijin, în ordinea de prioritate primită de la server. */
    suspend fun helpers(): List<PersonRef> = decode(KEY_HELPERS, PERSON_LIST).orEmpty()

    /** Oamenii pe care îi sprijin eu. */
    suspend fun supported(): List<PersonRef> = decode(KEY_SUPPORTED, PERSON_LIST).orEmpty()

    /** Oamenii mei de sprijin, așa cum i-a întors `PUT /me/helpers` (ordinea = prioritatea). */
    suspend fun setHelpers(helpers: List<PersonRef>) {
        store.edit { it[KEY_HELPERS] = Net.json.encodeToString(PERSON_LIST, helpers) }
    }

    /** Legăturile mele active, din `GET /me/family`: alt om sau alt telefon le-a putut schimba între timp. */
    suspend fun setLinks(helpers: List<PersonRef>, supported: List<PersonRef>) {
        store.edit { prefs ->
            prefs[KEY_HELPERS] = Net.json.encodeToString(PERSON_LIST, helpers)
            prefs[KEY_SUPPORTED] = Net.json.encodeToString(PERSON_LIST, supported)
        }
    }

    /**
     * Salvează local numărul de telefon al unui membru (pentru ACTION_DIAL).
     * @throws IllegalArgumentException dacă numărul nu arată a număr de telefon.
     */
    suspend fun setPhone(memberId: String, phone: String) {
        require(memberId.isNotBlank()) { "memberId lipsă" }
        val trimmed = phone.trim()
        val digits = trimmed.count { it.isDigit() }
        require(PHONE_ALLOWED.matches(trimmed) && digits in PHONE_MIN_DIGITS..PHONE_MAX_DIGITS) {
            "Numărul de telefon nu este corect."
        }
        store.edit { it[phoneKey(memberId)] = trimmed }
    }

    suspend fun phone(memberId: String): String? = data.first()[phoneKey(memberId)]

    /** Șterge toată sesiunea, inclusiv numerele de telefon salvate. */
    suspend fun clear() {
        store.edit { it.clear() }
        cachedToken = null
        tokenLoaded = true
    }

    /**
     * Pentru interceptorul OkHttp și cererea WebSocket (cod care nu e suspend).
     * Citește DataStore o singură dată, apoi folosește valoarea din memorie.
     * Nu o chemați de pe firul principal înainte de prima citire.
     */
    internal fun cachedTokenBlocking(): String? {
        if (tokenLoaded) return cachedToken
        return runBlocking(Dispatchers.IO) { token() }
    }

    private fun phoneKey(memberId: String) = stringPreferencesKey(PHONE_PREFIX + memberId)

    private suspend fun <T> decode(key: Preferences.Key<String>, serializer: KSerializer<T>): T? {
        val raw = data.first()[key] ?: return null
        // Logăm doar cheia și tipul erorii: mesajul excepției poate conține date din sesiune.
        return try {
            Net.json.decodeFromString(serializer, raw)
        } catch (e: SerializationException) {
            Log.e(TAG, "Câmpul ${key.name} din sesiune nu poate fi citit (${e.javaClass.simpleName})")
            null
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Câmpul ${key.name} din sesiune nu poate fi citit (${e.javaClass.simpleName})")
            null
        }
    }

    private val PERSON_LIST = ListSerializer(PersonRef.serializer())
}
