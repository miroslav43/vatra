package ro.vatra.core.net

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import ro.vatra.core.model.AgentActionsOut
import ro.vatra.core.model.AgentSettingsOut
import ro.vatra.core.model.AgentSettingsUpdate
import ro.vatra.core.model.EmptyRequest
import ro.vatra.core.model.KidProfilesOut
import ro.vatra.core.model.OkResponse
import ro.vatra.core.model.ParentProfile

/** Rutele agentului familiei, doar pentru tutori; fac parte din [KidsApi], deci prin `Net.kids()`. */
interface KidAgentApi {

    @GET("kids/{id}/profiles")
    suspend fun profiles(@Path("id") kidId: String): KidProfilesOut

    /** Poate dura ~30 s: după salvare, serverul compară cele două profiluri. */
    @ReadTimeout(seconds = 45)
    @PUT("kids/{id}/parent-profile")
    suspend fun saveParentProfile(@Path("id") kidId: String, @Body body: ParentProfile): KidProfilesOut

    @GET("kids/{id}/agent")
    suspend fun agentSettings(@Path("id") kidId: String): AgentSettingsOut

    /** 409 la pornire fără profilul scris de părinte. */
    @PUT("kids/{id}/agent")
    suspend fun updateAgent(@Path("id") kidId: String, @Body body: AgentSettingsUpdate): AgentSettingsOut

    @GET("kids/{id}/agent/actions")
    suspend fun agentActions(@Path("id") kidId: String): AgentActionsOut

    @POST("kids/{id}/agent/actions/seen")
    suspend fun agentActionsSeen(@Path("id") kidId: String, @Body body: EmptyRequest = EmptyRequest()): OkResponse

    /** Starea veche revine și agentul nu se mai atinge de ținta aceea; 409 dacă nu se mai poate. */
    @POST("kids/{id}/agent/actions/{actionId}/undo")
    suspend fun undoAgentAction(
        @Path("id") kidId: String,
        @Path("actionId") actionId: String,
        @Body body: EmptyRequest = EmptyRequest(),
    ): OkResponse
}
