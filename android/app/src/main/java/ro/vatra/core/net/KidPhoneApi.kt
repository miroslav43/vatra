package ro.vatra.core.net

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.core.model.MessageCheck
import ro.vatra.core.model.MessageCheckOut
import ro.vatra.core.model.PhoneMessagesUpdate
import ro.vatra.core.model.PhonePolicy
import ro.vatra.core.model.PhoneReport

/** Telefonul copilului (docs/plans/WP-K2-telefon.md); fac parte din [KidsApi], deci prin `Net.kids()`. */
interface KidPhoneApi {

    // Tutorele

    /** O aplicație se oprește sau se lasă cu `approve`, `kind` APP. */
    @GET("kids/{id}/phone")
    suspend fun phone(@Path("id") kidId: String): KidPhoneOut

    @PUT("kids/{id}/phone/messages")
    suspend fun updatePhoneMessages(@Path("id") kidId: String, @Body body: PhoneMessagesUpdate): KidPhoneOut

    // Telefonul copilului

    @GET("me/kid/phone")
    suspend fun phonePolicy(): PhonePolicy

    /** 409 până la informare sau dacă zona nu e pornită. */
    @PUT("me/kid/phone")
    suspend fun reportPhone(@Body body: PhoneReport): PhonePolicy

    /** 503: modelul nu răspunde, nimic nu s-a salvat; se mai încearcă. 409: verificarea e oprită. */
    @ReadTimeout(seconds = 30)
    @POST("me/kid/messages")
    suspend fun checkMessages(@Body body: MessageCheck): MessageCheckOut
}
