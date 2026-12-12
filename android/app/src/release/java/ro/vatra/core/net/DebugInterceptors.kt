package ro.vatra.core.net

import okhttp3.Interceptor

/** Release: fără loguri HTTP (logging-interceptor este doar debugImplementation). */
internal object DebugInterceptors {
    fun all(): List<Interceptor> = emptyList()
}
