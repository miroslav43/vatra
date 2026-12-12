package ro.vatra.core.net

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.AllGoodRequest
import ro.vatra.core.model.AllGoodResponse
import ro.vatra.core.model.AppealRequest
import ro.vatra.core.model.AppealResponse
import ro.vatra.core.model.CheckRequest
import ro.vatra.core.model.CheckResponse
import ro.vatra.core.model.ClassifyRequest
import ro.vatra.core.model.ClassifyResponse
import ro.vatra.core.model.ConsentCreate
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.ConsentUpdate
import ro.vatra.core.model.CreateFamilyRequest
import ro.vatra.core.model.CreateInviteRequest
import ro.vatra.core.model.DecisionResponse
import ro.vatra.core.model.EmptyRequest
import ro.vatra.core.model.HealthResponse
import ro.vatra.core.model.HelpRequest
import ro.vatra.core.model.HelpResponse
import ro.vatra.core.model.HelpersUpdate
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.InviteOut
import ro.vatra.core.model.JournalEntryOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.OkResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.PushTokenRequest
import ro.vatra.core.model.ShieldListsResponse
import ro.vatra.core.model.ShieldStatusRequest
import ro.vatra.core.model.StateResponse
import ro.vatra.core.model.SuggestionActionResponse
import ro.vatra.core.model.SuggestionResponse
import ro.vatra.core.model.TalkedResponse

/**
 * Toate rutele REST din 00-MASTER §3. Căile sunt RELATIVE, fără prefixul /v1: baseUrl-ul Retrofit este
 * `BuildConfig.BASE_URL + "/v1/"` (vezi Net.apiBaseUrl). Nu puneți „/” la începutul căilor: ar sări
 * peste /v1.
 *
 * Erori: un răspuns non-2xx aruncă retrofit2.HttpException; lipsa rețelei aruncă IOException.
 * Pentru mesaje pe înțeles în UI: NetErrors.userMessage(e).
 * Tokenul (Authorization: Bearer) îl adaugă automat clientul OkHttp din Net, din Session.
 */
interface VatraApi {

    @GET("health")
    suspend fun health(): HealthResponse

    // ------------------------------------------------------------ familie

    /** Fără token. Corpul este `{}`. */
    @POST("invites/{code}/accept")
    suspend fun acceptInvite(@Path("code") code: String, @Body body: EmptyRequest = EmptyRequest()): AcceptResponse

    /** Fără token. Creează familia și primul membru (ADULT); răspunsul are aceeași formă ca `accept`. */
    @POST("families")
    suspend fun createFamily(@Body body: CreateFamilyRequest): AcceptResponse

    /** Doar un ADULT al familiei. Codul e de unică folosință, valabil 7 zile. */
    @POST("families/{familyId}/invites")
    suspend fun createInvite(@Path("familyId") familyId: String, @Body body: CreateInviteRequest): InviteOut

    /** Doar familia mea: membrii și legăturile mele active. */
    @GET("me/family")
    suspend fun myFamily(): MyFamilyResponse

    /** Oamenii mei de sprijin, în ordinea priorității; cine iese din listă își pierde acordurile. */
    @PUT("me/helpers")
    suspend fun setHelpers(@Body body: HelpersUpdate): List<PersonRef>

    @POST("devices/push-token")
    suspend fun registerPushToken(@Body body: PushTokenRequest): OkResponse

    // ---------------------------------------------------- consimțăminte, jurnal

    @GET("me/consents")
    suspend fun consents(): List<ConsentOut>

    /** Acord nou, doar către un om de sprijin activ al meu; 409 dacă există deja unul activ. */
    @POST("me/consents")
    suspend fun createConsent(@Body body: ConsentCreate): ConsentOut

    @PUT("me/consents")
    suspend fun updateConsent(@Body body: ConsentUpdate): ConsentOut

    @GET("me/journal")
    suspend fun journal(): List<JournalEntryOut>

    // ---------------------------------------------------------- însoțitor

    @POST("companion/check")
    suspend fun check(@Body body: CheckRequest): CheckResponse

    /** Idempotentă prin request_id. */
    @POST("companion/help")
    suspend fun help(@Body body: HelpRequest): HelpResponse

    // ---------------------------------------------------- incidente, inbox

    @GET("incidents/{id}")
    suspend fun incident(@Path("id") incidentId: String): IncidentOut

    @GET("inbox")
    suspend fun inbox(): List<InboxItem>

    @POST("incidents/{id}/accept")
    suspend fun acceptIncident(@Path("id") incidentId: String, @Body body: EmptyRequest = EmptyRequest()): StateResponse

    @POST("incidents/{id}/close")
    suspend fun closeIncident(@Path("id") incidentId: String, @Body body: EmptyRequest = EmptyRequest()): StateResponse

    // -------------------------------------------------------------- scutul

    @GET("shield/lists")
    suspend fun shieldLists(@Query("since") since: Int): ShieldListsResponse

    @POST("shield/classify")
    suspend fun classify(@Body body: ClassifyRequest): ClassifyResponse

    @POST("shield/appeals")
    suspend fun appeal(@Body body: AppealRequest): AppealResponse

    @POST("shield/status")
    suspend fun shieldStatus(@Body body: ShieldStatusRequest): DecisionResponse

    // ------------------------------------- coloana „Țintă”: rezumat, propuneri, Legătura

    @POST("companion/all-good")
    suspend fun allGood(@Body body: AllGoodRequest): AllGoodResponse

    /** Doar propunerile și rezumatele primite (fără cererile de ajutor), pentru bunica și minor. */
    @GET("signals")
    suspend fun familySignals(): List<InboxItem>

    @POST("signals/{id}/talked")
    suspend fun talked(@Path("id") signalId: String, @Body body: EmptyRequest = EmptyRequest()): TalkedResponse

    /** Doar sugestia mea (principiul 5): nicio rută nu arată sugestia altcuiva. */
    @GET("me/suggestion")
    suspend fun suggestion(): SuggestionResponse

    @POST("me/suggestion/{id}/done")
    suspend fun suggestionDone(
        @Path("id") suggestionId: String,
        @Body body: EmptyRequest = EmptyRequest(),
    ): SuggestionActionResponse

    @POST("me/suggestion/{id}/notify")
    suspend fun suggestionNotify(
        @Path("id") suggestionId: String,
        @Body body: EmptyRequest = EmptyRequest(),
    ): SuggestionActionResponse

    @POST("me/suggestion/{id}/dismiss")
    suspend fun suggestionDismiss(
        @Path("id") suggestionId: String,
        @Body body: EmptyRequest = EmptyRequest(),
    ): SuggestionActionResponse
}
