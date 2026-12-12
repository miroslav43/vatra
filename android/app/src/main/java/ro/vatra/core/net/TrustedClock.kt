package ro.vatra.core.net

import android.os.SystemClock
import okhttp3.Interceptor
import okhttp3.Response
import ro.vatra.BuildConfig
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Ora serverului Vatra, dusă mai departe cu [SystemClock.elapsedRealtime]. Limita de minute și „Pauză pentru
 * adulți” nu se iau după ceasul televizorului: un copil îl poate muta din Setări. Până la primul răspuns al
 * serverului rămâne ceasul aparatului, iar [isAnchored] e false.
 */
object TrustedClock : Interceptor {

    private val host = BuildConfig.BASE_URL.substringAfter("://").substringBefore('/').substringBefore(':')

    /** Ora serverului minus elapsedRealtime; null până la primul răspuns. */
    @Volatile
    private var offsetMs: Long? = null

    val isAnchored: Boolean get() = offsetMs != null

    fun nowMs(): Long = offsetMs?.let { it + SystemClock.elapsedRealtime() } ?: System.currentTimeMillis()

    fun now(): Instant = Instant.ofEpochMilli(nowMs())

    fun today(): LocalDate = now().atZone(ZoneId.systemDefault()).toLocalDate()

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.request.url.host == host) {
            response.headers.getDate("Date")?.let { offsetMs = it.time - SystemClock.elapsedRealtime() }
        }
        return response
    }
}
