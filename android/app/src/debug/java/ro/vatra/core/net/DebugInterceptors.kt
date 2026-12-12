package ro.vatra.core.net

import okhttp3.Interceptor
import okhttp3.logging.HttpLoggingInterceptor

/**
 * Doar în debug: loguri HTTP la nivel BASIC (metodă, cale, cod, durată).
 * Fără corpuri și fără antete: nici text de mesaj, nici token în logcat.
 * Varianta release (src/release) întoarce o listă goală.
 */
internal object DebugInterceptors {
    fun all(): List<Interceptor> = listOf(
        HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC },
    )
}
