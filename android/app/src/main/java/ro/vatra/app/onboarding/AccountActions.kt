package ro.vatra.app.onboarding

import android.content.Context
import android.util.Log
import ro.vatra.core.Session
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.AccountCreate
import ro.vatra.core.model.LoginKind
import ro.vatra.core.model.LoginRequest
import ro.vatra.core.model.RecoverRequest
import ro.vatra.core.net.accountCall
import ro.vatra.core.net.deviceLabel
import ro.vatra.ui.theme.UiResult

/*
 * Apelurile ecranelor de cont din onboarding. Numele de utilizator, parola și codurile nu se scriu în log.
 */

private const val TAG = "VatraAccountFlow"
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_NOT_IMPLEMENTED = 501

/** Ce mai e de făcut cu contul omului care tocmai a intrat în familie. */
sealed interface AccountProbe {
    /** Încă nu are cont: se arată formularul. */
    data object Make : AccountProbe

    /** Are deja cont, serverul e mai vechi (fără conturi) sau contul îl pune altcineva: pasul se sare. */
    data object Skip : AccountProbe

    data class Failed(val message: String) : AccountProbe
}

/** `GET /me/account`: dacă nu mai e nimic de făcut, steagul „cont rămas de făcut” se șterge. */
suspend fun probeAccount(): AccountProbe = when (val result = accountCall("contul meu") { account() }) {
    is UiResult.Ok ->
        if (result.value.username == null && !result.value.managedByGuardian) {
            AccountProbe.Make
        } else {
            Session.setAccountPending(false)
            AccountProbe.Skip
        }
    is UiResult.Error -> when (result.httpCode) {
        HTTP_NOT_FOUND, HTTP_NOT_IMPLEMENTED, HTTP_FORBIDDEN -> {
            Session.setAccountPending(false)
            AccountProbe.Skip
        }
        else -> AccountProbe.Failed(result.message)
    }
}

/**
 * `POST /account/login` → Session.save. Golește copia locală a jurnalului, ca la codul de invitație: era a altcuiva,
 * dacă telefonul a mai fost folosit. @return null dacă a reușit, altfel mesajul pentru om.
 */
suspend fun logIn(context: Context, username: String, password: String): String? =
    when (val result = accountCall("intrarea cu cont") {
        login(LoginRequest(username.trim(), password, LoginKind.PHONE, deviceLabel()))
    }) {
        is UiResult.Ok -> {
            Session.save(result.value)
            VatraDb.get(context).journal().deleteAll()
            Log.i(TAG, "Telefonul a intrat cu cont, rolul ${result.value.member.role.wire}")
            null
        }
        is UiResult.Error -> result.message
    }

/**
 * `POST /account/recover` → Session.save. @return codul de recuperare NOU (cel vechi nu mai merge), de arătat
 * omului o singură dată, sau mesajul de eroare.
 */
suspend fun recoverAccount(
    context: Context,
    username: String,
    recoveryCode: String,
    newPassword: String,
    logoutOthers: Boolean,
): UiResult<String> {
    val request = RecoverRequest(
        username = username.trim(),
        recoveryCode = recoveryCode.trim(),
        newPassword = newPassword,
        logoutOthers = logoutOthers,
        kind = LoginKind.PHONE,
        label = deviceLabel(),
    )
    return when (val result = accountCall("recuperarea contului") { recover(request) }) {
        is UiResult.Ok -> {
            Session.save(result.value.session)
            VatraDb.get(context).journal().deleteAll()
            Log.i(TAG, "Telefonul a intrat cu codul de recuperare")
            UiResult.Ok(result.value.recoveryCode)
        }
        is UiResult.Error -> result
    }
}

/**
 * `POST /me/account`. @return codul de recuperare, de arătat omului o singură dată, sau mesajul de eroare
 * (nume luat, parolă prea scurtă: textele vin de la server).
 */
suspend fun createMyAccount(username: String, password: String): UiResult<String> =
    when (val result = accountCall("contul nou") { createAccount(AccountCreate(username.trim(), password)) }) {
        is UiResult.Ok -> {
            Session.setAccountPending(false)
            Log.i(TAG, "Contul a fost făcut")
            UiResult.Ok(result.value.recoveryCode)
        }
        is UiResult.Error -> result
    }
