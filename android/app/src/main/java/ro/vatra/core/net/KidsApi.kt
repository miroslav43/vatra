package ro.vatra.core.net

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import ro.vatra.core.model.*

/**
 * Rutele zonei copilului (docs/plans/WP-K0-copii.md), prin `Net.kids()`. Căile sunt relative, ca în [VatraApi].
 * Linkurile, căutările, codurile și ID-urile YouTube merg doar în corp, niciodată în cale.
 */
interface KidsApi : KidAgentApi, KidPhoneApi {

    // ------------------------------------------------ conectarea (fără token)

    @POST("pair/start")
    suspend fun pairStart(@Body body: PairStartRequest): PairStartResponse

    /** 404 secret necunoscut, 410 expirat sau deja folosit. */
    @POST("pair/poll")
    suspend fun pairPoll(@Body body: PairPollRequest): PairPollResponse

    // ------------------------------------------------ tutorele

    @GET("kids")
    suspend fun kids(): KidsResponse

    @POST("kids")
    suspend fun createKid(@Body body: KidCreate): KidOut

    @POST("kids/lookup")
    suspend fun lookup(@Body body: LookupRequest): LookupResponse

    @POST("kids/{id}/claim")
    suspend fun claimKid(@Path("id") kidId: String, @Body body: KidClaim): KidOut

    @POST("kids/{id}/guardians")
    suspend fun addGuardian(@Path("id") kidId: String, @Body body: GuardianAdd): KidOut

    @DELETE("kids/{id}/guardians/{memberId}")
    suspend fun removeGuardian(@Path("id") kidId: String, @Path("memberId") memberId: String): OkResponse

    @PUT("kids/{id}/settings")
    suspend fun updateSettings(@Path("id") kidId: String, @Body body: KidSettingsUpdate): KidOut

    /** Notificarea săptămânală a tutorelui care întreabă, când temele grele din profil cresc mult. */
    @GET("kids/{id}/theme-notify")
    suspend fun themeNotify(@Path("id") kidId: String): ThemeNotify

    @PUT("kids/{id}/theme-notify")
    suspend fun setThemeNotify(@Path("id") kidId: String, @Body body: ThemeNotify): ThemeNotify

    /** Codul de pe ecranul TV-ului sau al extensiei; 404 necunoscut, 410 expirat sau folosit. */
    @POST("kids/{id}/devices")
    suspend fun connectDevice(@Path("id") kidId: String, @Body body: PairClaimRequest): OkResponse

    @DELETE("kids/{id}/devices/{deviceId}")
    suspend fun disconnectDevice(@Path("id") kidId: String, @Path("deviceId") deviceId: String): OkResponse

    @GET("kids/{id}/approvals")
    suspend fun approvals(@Path("id") kidId: String): List<ApprovalOut>

    @POST("kids/{id}/approvals")
    suspend fun approve(@Path("id") kidId: String, @Body body: ApprovalCreate): ApprovalOut

    @DELETE("kids/{id}/approvals/{approvalId}")
    suspend fun removeApproval(@Path("id") kidId: String, @Path("approvalId") approvalId: String): OkResponse

    /** Doar cererile OPEN. */
    @GET("kids/{id}/requests")
    suspend fun requests(@Path("id") kidId: String): List<KidRequestOut>

    @POST("kids/{id}/requests/{requestId}/answer")
    suspend fun answerRequest(
        @Path("id") kidId: String,
        @Path("requestId") requestId: String,
        @Body body: RequestAnswer,
    ): OkResponse

    @GET("kids/{id}/history")
    suspend fun history(@Path("id") kidId: String, @Query("days") days: Int): HistoryResponse

    @DELETE("kids/{id}/history")
    suspend fun clearHistory(@Path("id") kidId: String): OkResponse

    @GET("kids/{id}/alerts")
    suspend fun alerts(@Path("id") kidId: String): List<KidAlertOut>

    @POST("kids/{id}/alerts/seen")
    suspend fun alertsSeen(@Path("id") kidId: String, @Body body: EmptyRequest = EmptyRequest()): OkResponse

    /** Șterge tot ce ține de zona copilului și deconectează TV-ul și extensia. */
    @DELETE("kids/{id}")
    suspend fun deleteKidZone(@Path("id") kidId: String): OkResponse

    /** 404 cât nu există încă un profil. */
    @GET("kids/{id}/profile")
    suspend fun profile(@Path("id") kidId: String): KidProfileOut

    /** Îl face acum, apoi îl compară cu al părintelui (până la ~70 s); 409 dacă încă nu sunt destule date. */
    @ReadTimeout(seconds = 90)
    @POST("kids/{id}/profile")
    suspend fun buildProfile(@Path("id") kidId: String, @Body body: EmptyRequest = EmptyRequest()): KidProfileOut

    @POST("kids/{id}/tier-advice/{adviceId}/answer")
    suspend fun answerTierAdvice(
        @Path("id") kidId: String,
        @Path("adviceId") adviceId: String,
        @Body body: TierAdviceAnswer,
    ): OkResponse

    // ------------------------------------------------ copilul

    /** 409 dacă niciun tutore nu a pornit zona copilului. */
    @GET("me/kid/policy")
    suspend fun policy(): KidPolicy

    @POST("me/kid/notice")
    suspend fun noticeSeen(@Body body: NoticeSeen): OkResponse

    @POST("me/kid/events")
    suspend fun sendEvents(@Body body: KidEventsRequest): KidEventsResponse

    /** Poate dura ~15 s: dacă e pornit, agentul familiei răspunde pe loc. */
    @ReadTimeout(seconds = 30)
    @POST("me/kid/requests")
    suspend fun ask(@Body body: KidRequestCreate): KidRequestOut

    /** 403 la treapta 1, 503 fără cheia YouTube pe server. */
    @POST("me/kid/search")
    suspend fun search(@Body body: KidSearchRequest): KidSearchResponse

    @POST("me/kid/channel")
    suspend fun channelVideos(@Body body: ChannelVideosRequest): ChannelVideosResponse

    @POST("me/kid/pause")
    suspend fun adultPause(@Body body: AdultPauseRequest): AdultPauseResponse

    /** Doar verifică PIN-ul părintelui: 403 greșit, 409 fără PIN, 429 după prea multe încercări. */
    @POST("me/kid/pin")
    suspend fun checkPin(@Body body: AdultPauseRequest): OkResponse

    @DELETE("me/kid/pause")
    suspend fun endAdultPause(): OkResponse

    @GET("me/kid/profile")
    suspend fun myProfile(): MyProfileResponse

    @POST("me/kid/profile/reply")
    suspend fun replyToProfile(@Body body: ProfileReply): OkResponse
}
