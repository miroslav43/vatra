package ro.vatra.core.net

import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import java.util.concurrent.TimeUnit

/**
 * Rețeaua aplicației: un singur client OkHttp, un singur Retrofit, un singur Json.
 *
 * Adresele:
 *  - BuildConfig.BASE_URL este gazda, FĂRĂ /v1 (ex. "http://localhost:8000", "https://cluj.solemtrix.ro");
 *  - REST: [apiBaseUrl] = BASE_URL + "/v1/"; căile din [VatraApi] sunt relative ("inbox", "companion/help");
 *  - WebSocket: [wsRequest]("companion/call") → ws(s)://gazda/v1/companion/call.
 */
object Net {

    private const val CONNECT_TIMEOUT_S = 10L
    private const val READ_TIMEOUT_S = 20L
    private const val WRITE_TIMEOUT_S = 20L
    private const val AUTHORIZATION = "Authorization"

    /**
     * - ignoreUnknownKeys: serverul poate adăuga câmpuri fără să strice aplicația;
     * - explicitNulls=false: câmpurile null nu pleacă (serverul are extra="forbid" și valori implicite);
     * - encodeDefaults=true: câmpul `type` al mesajelor WebSocket pleacă mereu.
     */
    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
    }

    /** Baza pentru Retrofit: gazda + "/v1/". */
    val apiBaseUrl: String = BuildConfig.BASE_URL.trimEnd('/') + "/v1/"

    private val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            .addInterceptor(SlowCalls)
            .addInterceptor(AuthInterceptor)
            .addInterceptor(SessionGuard)
            .addInterceptor(TrustedClock)
        DebugInterceptors.all().forEach { builder.addInterceptor(it) }
        builder.build()
    }

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    private val retrofitApi: VatraApi by lazy { retrofit.create(VatraApi::class.java) }

    private val kidsApi: KidsApi by lazy { retrofit.create(KidsApi::class.java) }

    private val accountApi: AccountApi by lazy { retrofit.create(AccountApi::class.java) }

    /**
     * Clientul comun, cu antetul Authorization adăugat din Session (dacă există token).
     * Pentru WebSocket cu ping: `Net.okHttp().newBuilder().pingInterval(15, SECONDS).build()`.
     */
    fun okHttp(): OkHttpClient = client

    fun api(): VatraApi = retrofitApi

    /** Zona copilului: TV, extensie, „Copiii mei”. */
    fun kids(): KidsApi = kidsApi

    /** Contul meu, dispozitivele mele, familia mea; apelat prin [accountCall]. */
    fun account(): AccountApi = accountApi

    /**
     * Cererea pentru un WebSocket de sub /v1, cu antetul Authorization.
     * @param path relativ la /v1, cu sau fără „/” la început: "companion/call" sau "/companion/call".
     */
    fun wsRequest(path: String): Request {
        val wsBase = when {
            BuildConfig.BASE_URL.startsWith("https://") -> "wss://" + BuildConfig.BASE_URL.removePrefix("https://")
            BuildConfig.BASE_URL.startsWith("http://") -> "ws://" + BuildConfig.BASE_URL.removePrefix("http://")
            else -> error("BASE_URL fără http(s):// — verificați vatra.baseUrl")
        }.trimEnd('/')
        val url = "$wsBase/v1/${path.trimStart('/')}"
        val builder = Request.Builder().url(url)
        Session.cachedTokenBlocking()?.let { builder.header(AUTHORIZATION, "Bearer $it") }
        return builder.build()
    }

    /** Adaugă tokenul dispozitivului dacă cererea nu are deja antetul. */
    private object AuthInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val request = chain.request()
            if (request.header(AUTHORIZATION) != null) return chain.proceed(request)
            val token = Session.cachedTokenBlocking() ?: return chain.proceed(request)
            return chain.proceed(request.newBuilder().header(AUTHORIZATION, "Bearer $token").build())
        }
    }
}
