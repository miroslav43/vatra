package ro.vatra.core.net

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import ro.vatra.core.model.*

/**
 * Conturile și „Familia mea” (docs/plans/WP-K3-conturi.md), prin `Net.account()`. Erorile 403, 404, 409, 410, 422 și 429 au
 * un mesaj în română, scris de server: folosiți `accountCall`, care îl întoarce.
 */
interface AccountApi {

    // ------------------------------------------------ fără token

    /** Același om, pe un telefon nou. 422 nume sau parolă greșite, 429 după prea multe încercări. */
    @POST("account/login")
    suspend fun login(@Body body: LoginRequest): AcceptResponse

    @POST("account/recover")
    suspend fun recover(@Body body: RecoverRequest): RecoverResponse

    // ------------------------------------------------ contul meu (adult sau bunic; copilul primește 403)

    @GET("me/account")
    suspend fun account(): AccountOut

    /** 409 dacă am deja cont sau numele e luat. */
    @POST("me/account")
    suspend fun createAccount(@Body body: AccountCreate): AccountCreated

    /** 403 la parola de acum greșită. Vine și un cod de recuperare nou: cel vechi nu mai merge. */
    @POST("me/account/password")
    suspend fun changePassword(@Body body: PasswordChange): RecoveryCodeOut

    @POST("me/account/recovery-code")
    suspend fun renewRecoveryCode(@Body body: PasswordConfirm): RecoveryCodeOut

    @GET("me/devices")
    suspend fun myDevices(): List<MyDeviceOut>

    /** 409 pentru telefonul de acum. */
    @DELETE("me/devices/{id}")
    suspend fun disconnectMyDevice(@Path("id") deviceId: String): OkResponse

    /** „Ieși din cont” pentru adult și bunic. 403 pe telefonul unui copil cu zona pornită: acolo, [kidLogout]. */
    @POST("devices/logout")
    suspend fun logout(@Body body: EmptyRequest = EmptyRequest()): OkResponse

    // ------------------------------------------------ familia mea

    /** Invitațiile încă bune; doar pentru adulți. */
    @GET("families/{familyId}/invites")
    suspend fun invites(@Path("familyId") familyId: String): List<InviteItem>

    /** 404 dacă a fost deja folosită. */
    @DELETE("families/{familyId}/invites/{code}")
    suspend fun cancelInvite(@Path("familyId") familyId: String, @Path("code") code: String): OkResponse

    /** 409 dacă sunt tutore sau singurul adult și vreau să trec pe ELDER. */
    @PATCH("me")
    suspend fun updateMe(@Body body: MeUpdate): MemberOut

    /** Îmi șterge profilul și contul. 409 dacă un copil ar rămâne fără tutore sau familia fără adult. */
    @POST("me/leave")
    suspend fun leaveFamily(@Body body: EmptyRequest = EmptyRequest()): OkResponse

    /** Un adult îi dă unui bunic rolul de adult. */
    @POST("families/{familyId}/members/{memberId}/adult")
    suspend fun makeAdult(@Path("familyId") familyId: String, @Path("memberId") memberId: String): MemberOut

    /** Doar un profil nefolosit de 7 zile; 409 altfel. */
    @DELETE("families/{familyId}/members/{memberId}")
    suspend fun removeMember(@Path("familyId") familyId: String, @Path("memberId") memberId: String): OkResponse

    // ------------------------------------------------ copilul

    @PUT("kids/{id}/account")
    suspend fun setKidAccount(@Path("id") kidId: String, @Body body: KidAccountUpdate): KidOut

    /** Aceleași limite și erori ca la conectare: 404 cod necunoscut, 410 expirat sau folosit. */
    @POST("kids/{id}/devices/preview")
    suspend fun previewDevice(@Path("id") kidId: String, @Body body: PairClaimRequest): PairPreview

    @POST("kids/{id}/guardian-offer")
    suspend fun acceptGuardianOffer(@Path("id") kidId: String, @Body body: GuardianAccept = GuardianAccept()): KidOut

    @DELETE("kids/{id}/guardian-offer")
    suspend fun declineGuardianOffer(@Path("id") kidId: String): OkResponse

    /** De pe telefonul copilului: 403 la PIN greșit, 409 dacă părintele n-a ales unul. */
    @POST("me/kid/logout")
    suspend fun kidLogout(@Body body: KidLogoutRequest): OkResponse
}
