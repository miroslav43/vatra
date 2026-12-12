package ro.vatra.ui.theme

import android.util.Log
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import ro.vatra.core.net.NetErrors
import java.io.IOException

/** Rezultatul unui apel de rețea făcut dintr-un ecran: valoarea sau mesajul pe înțeles. */
sealed interface UiResult<out T> {
    data class Ok<T>(val value: T) : UiResult<T>
    data class Error(val message: String, val httpCode: Int? = null) : UiResult<Nothing>
}

/**
 * Rulează un apel la server și transformă erorile cunoscute în mesaje pentru om (NetErrors).
 * Logul are doar [what], codul HTTP și tipul erorii; niciodată corpul cererii sau al răspunsului.
 */
suspend fun <T> uiCall(tag: String, what: String, block: suspend () -> T): UiResult<T> = try {
    UiResult.Ok(block())
} catch (e: HttpException) {
    Log.w(tag, "$what: HTTP ${e.code()}")
    UiResult.Error(NetErrors.userMessage(e), e.code())
} catch (e: IOException) {
    Log.w(tag, "$what: rețea (${e.javaClass.simpleName})")
    UiResult.Error(NetErrors.userMessage(e))
} catch (e: SerializationException) {
    Log.w(tag, "$what: răspuns necunoscut (${e.javaClass.simpleName})")
    UiResult.Error(NetErrors.userMessage(e))
} catch (e: IllegalArgumentException) {
    Log.w(tag, "$what: date invalide (${e.javaClass.simpleName})")
    UiResult.Error(NetErrors.userMessage(e))
}
