package ro.vatra.app.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.Session
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import java.io.IOException

private const val TAG = "VatraOnboarding"

/** Codurile de invitație: litere, cifre, „-” și „_” (în demo: MARIA1, ANDREI1, IOANA1). */
private val INVITE_CODE_REGEX = Regex("^[A-Z0-9_-]{3,32}$")
private const val HTTP_BAD_REQUEST = 400
private const val HTTP_NOT_FOUND = 404
private const val HTTP_GONE = 410
private const val HTTP_UNPROCESSABLE = 422

/** Pașii de după codul de invitație, în ordinea în care apar. */
enum class OnboardingStep { HELPER_PHONES, PROTECTION, SUPPORTED_PHONES }

/** Ce pași are omul, după rolul și legăturile primite la `accept`. */
data class OnboardingPlan(
    val role: Role?,
    val helpers: List<PersonRef>,
    val supported: List<PersonRef>,
) {
    val steps: List<OnboardingStep> = buildList {
        if (helpers.isNotEmpty()) add(OnboardingStep.HELPER_PHONES)
        if (role == Role.ELDER) add(OnboardingStep.PROTECTION)
        if (supported.isNotEmpty()) add(OnboardingStep.SUPPORTED_PHONES)
    }

    companion object {
        suspend fun load(): OnboardingPlan =
            OnboardingPlan(role = Session.member()?.role, helpers = Session.helpers(), supported = Session.supported())
    }
}

/** Normalizează codul scris de om: fără spații, cu majuscule. */
fun normalizeInviteCode(raw: String): String = raw.filterNot { it.isWhitespace() }.uppercase()

/**
 * `POST /invites/{code}/accept` → Session.save. Golește copia locală a jurnalului (era a altcuiva,
 * dacă telefonul a mai fost folosit). @return null dacă a reușit, altfel mesajul pentru om.
 */
suspend fun acceptInvite(context: Context, rawCode: String): String? {
    val code = normalizeInviteCode(rawCode)
    if (!INVITE_CODE_REGEX.matches(code)) return "Codul are doar litere și cifre, de exemplu MARIA1."
    return try {
        val response = Net.api().acceptInvite(code)
        Session.save(response)
        VatraDb.get(context).journal().deleteAll()
        Log.i(TAG, "Telefonul a intrat în familie, rolul ${response.member.role.wire}")
        null
    } catch (e: HttpException) {
        Log.w(TAG, "Codul de invitație a fost refuzat: HTTP ${e.code()}")
        when (e.code()) {
            HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_GONE, HTTP_UNPROCESSABLE ->
                "Codul nu este bun. Verifică-l și încearcă din nou."
            else -> NetErrors.userMessage(e)
        }
    } catch (e: IOException) {
        Log.w(TAG, "Codul nu a ajuns la server (${e.javaClass.simpleName})")
        NetErrors.userMessage(e)
    } catch (e: SerializationException) {
        Log.w(TAG, "Răspuns necunoscut la cod (${e.javaClass.simpleName})")
        NetErrors.userMessage(e)
    }
}

/** Pe Android 13+ notificările cer permisiune la rulare. */
fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

/** @return null dacă toate numerele scrise s-au salvat, altfel mesajul cu numele greșite. */
suspend fun savePhones(people: List<PersonRef>, phones: Map<String, String>): String? {
    val invalid = people.filter { person ->
        val phone = phones[person.id].orEmpty().trim()
        phone.isNotEmpty() && !trySetPhone(person.id, phone)
    }
    if (invalid.isEmpty()) return null
    val names = invalid.joinToString(", ") { it.displayName }
    return "Numărul pentru $names nu pare corect. Scrie-l doar cu cifre, de exemplu 0722 123 456."
}

private suspend fun trySetPhone(memberId: String, phone: String): Boolean = try {
    Session.setPhone(memberId, phone)
    true
} catch (e: IllegalArgumentException) {
    false
}
