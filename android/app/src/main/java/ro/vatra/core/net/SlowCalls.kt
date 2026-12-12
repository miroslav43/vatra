package ro.vatra.core.net

import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.Invocation
import java.util.concurrent.TimeUnit

/**
 * Pe o rută la care serverul întreabă AI-ul înainte să răspundă: câte secunde așteptăm răspunsul.
 * Rutele fără ea rămân la timpul obișnuit din [Net].
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class ReadTimeout(val seconds: Int)

/** Aplică [ReadTimeout] doar cererii pentru care e scris. */
internal object SlowCalls : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val slow = request.tag(Invocation::class.java)?.method()?.getAnnotation(ReadTimeout::class.java)
        val patient = if (slow == null) chain else chain.withReadTimeout(slow.seconds, TimeUnit.SECONDS)
        return patient.proceed(request)
    }
}
