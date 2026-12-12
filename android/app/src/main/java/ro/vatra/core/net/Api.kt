package ro.vatra.core.net

import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.AppealRequest
import ro.vatra.core.model.AppealResponse
import ro.vatra.core.model.CheckRequest
import ro.vatra.core.model.CheckResponse
import ro.vatra.core.model.ClassifyRequest
import ro.vatra.core.model.ClassifyResponse
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.ConsentUpdate
import ro.vatra.core.model.CreateFamilyRequest
import ro.vatra.core.model.CreateInviteRequest
import ro.vatra.core.model.DecisionResponse
import ro.vatra.core.model.EmptyRequest
import ro.vatra.core.model.HealthResponse
import ro.vatra.core.model.HelpRequest
import ro.vatra.core.model.HelpResponse
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.InviteOut
import ro.vatra.core.model.JournalEntryOut
import ro.vatra.core.model.OkResponse
import ro.vatra.core.model.PushTokenRequest
import ro.vatra.core.model.ShieldListsResponse
import ro.vatra.core.model.ShieldStatusRequest
import ro.vatra.core.model.StateResponse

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

    /** Nefolosită în demo (familia vine din seed). Forma răspunsului nu e în §3: TODO de confirmat cu banda A. */
    @POST("families")
    suspend fun createFamily(@Body body: CreateFamilyRequest): JsonObject

    /** Nefolosită în demo (invitațiile vin din seed). */
    @POST("families/{familyId}/invites")
    suspend fun createInvite(@Path("familyId") familyId: String, @Body body: CreateInviteRequest): InviteOut

    @POST("devices/push-token")
    suspend fun registerPushToken(@Body body: PushTokenRequest): OkResponse

    // ---------------------------------------------------- consimțăminte, jurnal

    @GET("me/consents")
    suspend fun consents(): List<ConsentOut>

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
}
