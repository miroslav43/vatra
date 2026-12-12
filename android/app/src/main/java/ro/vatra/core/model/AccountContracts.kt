package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Conturile și „Familia mea”: oglinda backend/app/contracts_accounts.py și contracts_family.py
 * (docs/plans/WP-K3-conturi.md). Rutele sunt în core/net/AccountApi.kt. Regulile numelui și ale parolei le spune
 * serverul, în română (422). Parolele și codul de recuperare nu se scriu nicăieri pe telefon și nu ajung în log.
 */

const val USERNAME_MAX_LENGTH = 32
const val PASSWORD_MIN_LENGTH = 8
const val PASSWORD_MAX_LENGTH = 128

@Serializable
enum class LoginKind {
    @SerialName("PHONE") PHONE,
    @SerialName("TV") TV,
    @SerialName("BROWSER") BROWSER,
    @SerialName("WEB") WEB,
}

@Serializable
class LoginRequest(val username: String, val password: String, val kind: LoginKind, val label: String? = null)

@Serializable
class RecoverRequest(
    val username: String,
    @SerialName("recovery_code") val recoveryCode: String,
    @SerialName("new_password") val newPassword: String,
    @SerialName("logout_others") val logoutOthers: Boolean = false,
    val kind: LoginKind = LoginKind.PHONE,
    val label: String? = null,
)

/** [recoveryCode] e altul: cel folosit nu mai merge. */
@Serializable
class RecoverResponse(val session: AcceptResponse, @SerialName("recovery_code") val recoveryCode: String)

@Serializable
class AccountCreate(val username: String, val password: String)

/** [recoveryCode] se arată o singură dată. */
@Serializable
class AccountCreated(val username: String, @SerialName("recovery_code") val recoveryCode: String)

/** [username] null = încă nu are cont. [managedByGuardian]: la copii, contul îl pune părintele. */
@Serializable
data class AccountOut(
    val username: String? = null,
    @SerialName("managed_by_guardian") val managedByGuardian: Boolean = false,
)

@Serializable
class PasswordChange(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
    @SerialName("logout_others") val logoutOthers: Boolean = false,
)

@Serializable
class PasswordConfirm(@SerialName("current_password") val currentPassword: String)

@Serializable
class RecoveryCodeOut(@SerialName("recovery_code") val recoveryCode: String)

/** [current]: telefonul din mână; de pe el se iese, nu se deconectează. */
@Serializable
data class MyDeviceOut(
    val id: String,
    val kind: LoginKind,
    val label: String,
    val current: Boolean,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

/** O invitație încă bună. */
@Serializable
data class InviteItem(
    val code: String,
    val role: Role,
    @SerialName("display_name") val displayName: String,
    @SerialName("expires_at") val expiresAt: String? = null,
)

/** Doar câmpurile ne-null se schimbă. Singur trec doar pe ELDER; pe ADULT îl trece un adult (`makeAdult`). */
@Serializable
data class MeUpdate(@SerialName("display_name") val displayName: String? = null, val role: Role? = null)

// -------------------------------------------------------------- contul copilului

/** [username] null: rămâne cel vechi. [logoutDevices]: telefonul, TV-ul și browserul lui cer din nou să intre. */
@Serializable
class KidAccountUpdate(
    val username: String? = null,
    val password: String,
    @SerialName("logout_devices") val logoutDevices: Boolean = false,
)

@Serializable
class KidLogoutRequest(val pin: String)

/** Ce dispozitiv arată codul, înainte să fie conectat. */
@Serializable
data class PairPreview(val kind: KidDeviceKind, val label: String)

@Serializable
class GuardianAccept(@SerialName("consent_version") val consentVersion: Int = GUARDIAN_CONSENT_VERSION)

/** Cineva îmi propune să fiu tutorele unui copil. */
@Serializable
data class GuardianOfferOut(
    val kid: PersonRef,
    @SerialName("offered_by") val offeredBy: String,
    @SerialName("created_at") val createdAt: String,
)
