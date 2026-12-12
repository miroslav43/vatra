package ro.vatra.core.net

import android.os.Build
import retrofit2.HttpException
import ro.vatra.ui.plans.serverDetail
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraAccount"
private const val LABEL_MAX_LENGTH = 60

/** Codurile la care rutele de cont și de familie scriu un mesaj pentru om. */
private val READABLE_CODES = setOf(403, 404, 409, 410, 422, 429)

/** Ca `kidCall`: un apel la [AccountApi], cu mesajul în română scris de server, dacă există. [what] ajunge în log. */
suspend fun <T> accountCall(what: String, block: suspend AccountApi.() -> T): UiResult<T> {
    var detail: String? = null
    val result = uiCall(TAG, what) {
        try {
            Net.account().block()
        } catch (e: HttpException) {
            detail = serverDetail(e, READABLE_CODES)
            throw e
        }
    }
    val message = detail
    return if (result is UiResult.Error && message != null) result.copy(message = message) else result
}

/** „Samsung SM-A546B”: cum apare dispozitivul în listele de dispozitive. Nu e numele pus de om telefonului. */
fun deviceLabel(): String {
    val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
    val model = Build.MODEL.orEmpty()
    val label = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
    return label.trim().take(LABEL_MAX_LENGTH).ifBlank { "Telefon" }
}
