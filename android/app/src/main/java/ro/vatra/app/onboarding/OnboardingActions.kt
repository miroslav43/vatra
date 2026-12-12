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
import ro.vatra.core.model.CreateFamilyRequest
import ro.vatra.core.model.NAME_MAX_LENGTH
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.core.net.NetErrors
import ro.vatra.ui.family.loadFamily
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall
import java.io.IOException

private const val TAG = "VatraOnboarding"

/** Codurile de invitație: litere, cifre, „-” și „_” (în demo: MARIA1, ANDREI1, IOANA1). */
private val INVITE_CODE_REGEX = Regex("^[A-Z0-9_-]{3,32}$")
private const val HTTP_BAD_REQUEST = 400
private const val HTTP_NOT_FOUND = 404
private const val HTTP_GONE = 410
private const val HTTP_UNPROCESSABLE = 422

/** Pașii de după intrarea în familie, în ordinea în care apar. */
enum class OnboardingStep { HELPER_PHONES, PROTECTION, SUPPORTED_PHONES, KIDS, INVITE_FAMILY, CHOOSE_HELPERS }

/**
 * Ce pași are omul, după rolul și legăturile lui:
 *  - familia din seed: numerele oamenilor de sprijin / ale celor sprijiniți, ca înainte;
 *  - cel care tocmai a creat familia (singur în ea): „Ai copii?”, apoi pasul opțional „Invită-ți familia”;
 *  - cine intră într-o familie nouă, fără oameni de sprijin: pasul „Oamenii tăi de sprijin” (la un copil, cu
 *    tutorii arătați primii, iar „Nu vreau acum” e un buton clar, nu o săritură din greșeală).
 * Un copil fără telefon nu apare ca om de sprijin sau ca om de sunat. Dacă `GET /me/family` nu merge (fără rețea),
 * pașii de familie se sar; ecranele rămân în meniu.
 *
 * @param createdNow familia a fost creată chiar acum, pe telefonul acesta.
 * @param guardianNames numele tutorilor, pentru un copil (din `GET /me/kid/policy`, dacă a răspuns).
 */
data class OnboardingPlan(
    val role: Role?,
    val helpers: List<PersonRef>,
    val supported: List<PersonRef>,
    val familyId: String? = null,
    val othersInFamily: Int = 0,
    val createdNow: Boolean = false,
    val guardianNames: List<String> = emptyList(),
) {
    val steps: List<OnboardingStep> = buildList {
        if (helpers.isNotEmpty()) add(OnboardingStep.HELPER_PHONES)
        if (role == Role.ELDER) add(OnboardingStep.PROTECTION)
        if (supported.isNotEmpty()) add(OnboardingStep.SUPPORTED_PHONES)
        if (familyId != null && role == Role.ADULT && createdNow && othersInFamily == 0) {
            add(OnboardingStep.KIDS)
            add(OnboardingStep.INVITE_FAMILY)
        }
        if (familyId != null && othersInFamily > 0 && helpers.isEmpty()) add(OnboardingStep.CHOOSE_HELPERS)
    }

    companion object {
        suspend fun load(createdNow: Boolean = false): OnboardingPlan {
            val me = Session.member()
            val family = (loadFamily() as? UiResult.Ok)?.value
            val reachable = family?.members?.filter { it.hasPhone }?.map { it.id }?.toSet()
            val guardians = if (me?.isMinor == true) loadGuardianNames() else emptyList()
            return OnboardingPlan(
                role = me?.role,
                helpers = Session.helpers().filter { reachable == null || it.id in reachable },
                supported = Session.supported().filter { reachable == null || it.id in reachable },
                familyId = family?.family?.id,
                othersInFamily = family?.members?.count { it.id != me?.id } ?: 0,
                createdNow = createdNow,
                guardianNames = guardians,
            )
        }

        private suspend fun loadGuardianNames(): List<String> =
            (uiCall(TAG, "tutorii") { Net.kids().policy() } as? UiResult.Ok)?.value?.guardians.orEmpty()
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
        // Un copil nu își face singur contul: îl pune tutorele lui.
        Session.save(response, accountPending = !response.member.isMinor)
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

/**
 * `POST /families` → Session.save (răspunsul are forma de la `accept`; cel care creează e ADULT).
 * @return null dacă a reușit, altfel mesajul pentru om.
 */
suspend fun createFamily(context: Context, rawFamilyName: String, rawMyName: String): String? {
    val familyName = rawFamilyName.trim()
    val myName = rawMyName.trim()
    if (familyName.isEmpty() || myName.isEmpty()) return "Scrie numele familiei și numele tău."
    if (familyName.length > NAME_MAX_LENGTH || myName.length > NAME_MAX_LENGTH) {
        return "Numele este prea lung: cel mult $NAME_MAX_LENGTH de litere."
    }
    return try {
        val response = Net.api().createFamily(CreateFamilyRequest(familyName = familyName, displayName = myName))
        Session.save(response, accountPending = true)
        VatraDb.get(context).journal().deleteAll()
        Log.i(TAG, "Familie nouă creată, rolul ${response.member.role.wire}")
        null
    } catch (e: HttpException) {
        Log.w(TAG, "Familia nu a fost creată: HTTP ${e.code()}")
        if (e.code() == HTTP_UNPROCESSABLE) "Numele nu sunt bune. Verifică-le și încearcă din nou." else NetErrors.userMessage(e)
    } catch (e: IOException) {
        Log.w(TAG, "Cererea nu a ajuns la server (${e.javaClass.simpleName})")
        NetErrors.userMessage(e)
    } catch (e: SerializationException) {
        Log.w(TAG, "Răspuns necunoscut la crearea familiei (${e.javaClass.simpleName})")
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
