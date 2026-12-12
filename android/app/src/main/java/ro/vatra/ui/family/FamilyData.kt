package ro.vatra.ui.family

import ro.vatra.core.Session
import ro.vatra.core.model.ConsentCreate
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.ConsentUpdate
import ro.vatra.core.model.HelpersUpdate
import ro.vatra.core.model.InviteItem
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.model.SignalType
import ro.vatra.core.net.Net
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/*
 * Familia mea și oamenii mei de sprijin: apelurile la server și regulile mici folosite de ecrane.
 * Principiul 5: fiecare își alege singur oamenii de sprijin și acordurile; nimic de aici nu scrie
 * în numele altcuiva (rutele `me/…` lucrează doar pentru omul de pe acest telefon).
 */

private const val TAG = "VatraFamily"

/** Cât e valabil un cod de invitație (backend: INVITE_TTL). */
const val INVITE_VALID_DAYS = 7

/**
 * `GET /me/family`; la reușită, actualizează și legăturile din Session (oamenii mei de sprijin și
 * cei pe care îi sprijin), fiindcă alt om le-a putut schimba între timp (ex. bunica l-a ales pe Andrei).
 */
suspend fun loadFamily(): UiResult<MyFamilyResponse> {
    val result = uiCall(TAG, "familia mea") { Net.api().myFamily() }
    if (result is UiResult.Ok) {
        val fresh = result.value
        if (fresh.helpers != Session.helpers() || fresh.supported != Session.supported()) {
            Session.setLinks(fresh.helpers, fresh.supported)
        }
        // Numele sau rolul meu l-a putut schimba alt telefon al meu, sau un adult (bunicul care a devenit adult).
        val me = Session.member()
        val mine = fresh.members.firstOrNull { it.id == me?.id }
        if (me != null && mine != null && mine != me) Session.updateMember(mine)
    }
    return result
}

/** `GET /families/{id}/invites`: invitațiile încă bune, doar pentru adulți. */
suspend fun loadInvites(familyId: String): UiResult<List<InviteItem>> =
    accountCall("invitațiile trimise") { invites(familyId) }

suspend fun loadConsents(): UiResult<List<ConsentOut>> = uiCall(TAG, "acordurile") { Net.api().consents() }

/** `PUT /me/helpers` cu ordinea dată; la reușită, lista locală din Session (folosită de „Ajutor acum”). */
suspend fun saveHelpers(people: List<PersonRef>): UiResult<List<PersonRef>> {
    val result = uiCall(TAG, "oamenii de sprijin") { Net.api().setHelpers(HelpersUpdate(people.map { it.id })) }
    if (result is UiResult.Ok) Session.setHelpers(result.value)
    return result
}

/**
 * Comutatorul „Cererea de ajutor pleacă automat la risc mare” pentru un om de sprijin:
 * fără acord activ → `POST /me/consents`; cu acord activ → `PUT /me/consents` (auto_send).
 */
suspend fun setAutoSend(active: ConsentOut?, helperId: String, autoSend: Boolean): UiResult<ConsentOut> =
    if (active == null) {
        uiCall(TAG, "acord nou") { Net.api().createConsent(ConsentCreate(recipientId = helperId, autoSend = autoSend)) }
    } else {
        uiCall(TAG, "schimbarea acordului") { Net.api().updateConsent(ConsentUpdate(grantId = active.id, autoSend = autoSend)) }
    }

/** Acordul activ (nerevocat, neexpirat) pentru cererile de ajutor către acest om, dacă există. */
fun activeHelpGrant(consents: List<ConsentOut>, helperId: String, now: Instant = Instant.now()): ConsentOut? =
    consents.lastOrNull { consent ->
        consent.recipientId == helperId &&
            consent.signalType == SignalType.HELP_REQUEST &&
            consent.revokedAt == null &&
            consent.expiresAt?.let { expires -> parseInstant(expires)?.isAfter(now) ?: false } ?: true
    }

/** Acordul activ pentru rezumatul săptămânal (ALL_GOOD) către acest om, dacă există. */
fun activeSummaryGrant(consents: List<ConsentOut>, helperId: String, now: Instant = Instant.now()): ConsentOut? =
    consents.lastOrNull { consent ->
        consent.recipientId == helperId &&
            consent.signalType == SignalType.ALL_GOOD &&
            consent.revokedAt == null &&
            consent.expiresAt?.let { expires -> parseInstant(expires)?.isAfter(now) ?: false } ?: true
    }

/**
 * Comutatorul „Trimite-i lui X un rezumat săptămânal (doar numere)”: pornit → `POST /me/consents`
 * cu ALL_GOOD și auto_send=true (rezumatul pleacă singur); oprit → revocarea acordului.
 */
suspend fun setSummary(active: ConsentOut?, helperId: String, on: Boolean): UiResult<ConsentOut?> = when {
    on && active == null -> uiCall(TAG, "rezumat nou") {
        Net.api().createConsent(ConsentCreate(recipientId = helperId, autoSend = true, signalType = SignalType.ALL_GOOD))
    }
    !on && active != null -> uiCall(TAG, "oprirea rezumatului") {
        Net.api().updateConsent(ConsentUpdate(grantId = active.id, revoked = true))
    }
    else -> UiResult.Ok(active)
}

/** Lista nouă cu acordul înlocuit (după id) sau adăugat la final. */
fun withConsent(consents: List<ConsentOut>, updated: ConsentOut): List<ConsentOut> =
    if (consents.any { it.id == updated.id }) {
        consents.map { if (it.id == updated.id) updated else it }
    } else {
        consents + updated
    }

/** Lista nouă, cu elementul de pe [index] mutat cu [delta] poziții (-1 = mai sus); în afara listei, aceeași. */
fun <T> moved(list: List<T>, index: Int, delta: Int): List<T> {
    val target = index + delta
    if (index !in list.indices || target !in list.indices) return list
    return list.toMutableList().apply { add(target, removeAt(index)) }.toList()
}

/** Numele rolului, pe înțelesul bunicii. */
fun roleLabel(role: Role): String = when (role) {
    Role.ELDER -> "Bunică sau bunic"
    Role.MINOR -> "Copil"
    Role.ADULT -> "Adult"
}

/** „primul”, „al doilea”…: cine e anunțat în ce ordine. */
fun orderLabel(position: Int): String = when (position) {
    1 -> "Anunțat primul"
    2 -> "Anunțat al doilea"
    3 -> "Anunțat al treilea"
    4 -> "Anunțat al patrulea"
    else -> "Anunțat al cincilea"
}

/** Textul trimis prin „Trimite codul”. Codul nu se loghează nicăieri. */
fun inviteShareText(code: String): String =
    "Te invit în familia noastră din Vatra. Deschide aplicația Vatra, apasă „Am un cod de invitație” " +
        "și scrie codul: $code. Merge o singură dată, timp de $INVITE_VALID_DAYS zile."

/** Codul în grupuri de câte 5 caractere, ca să se citească ușor („ABCDE 23456”). */
fun spacedCode(code: String): String = code.chunked(5).joinToString(" ")

private fun parseInstant(iso: String): Instant? = try {
    OffsetDateTime.parse(iso.trim()).toInstant()
} catch (e: DateTimeParseException) {
    null
}
