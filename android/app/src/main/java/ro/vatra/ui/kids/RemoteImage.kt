package ro.vatra.ui.kids

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.VatraColors
import java.io.IOException

/** O imagine mică de pe internet (miniatura unui video). Cât nu e gata sau dacă lipsește, un fundal gri. */
@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier) {
    key(url) {
        val bitmap by produceState(initialValue = url?.let(RemoteImages::cached)) {
            if (value == null && url != null) value = RemoteImages.load(url)
        }
        Box(modifier = modifier.background(VatraColors.CalmContainer)) {
            bitmap?.let {
                // Titlul de lângă imagine spune deja ce e; TalkBack n-are ce citi aici.
                Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
        }
    }
}

private object RemoteImages {
    private const val CACHE_ENTRIES = 60
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val TARGET_WIDTH = 360

    private val cache = LruCache<String, ImageBitmap>(CACHE_ENTRIES)

    /**
     * Fără interceptorii aplicației: tokenul Vatra nu are ce căuta la serverele YouTube, iar logul HTTP din
     * debug ar scrie adresa imaginii, care conține ID-ul video-ului.
     */
    private val client: OkHttpClient by lazy {
        Net.okHttp().newBuilder().apply { interceptors().clear() }.build()
    }

    fun cached(url: String): ImageBitmap? = cache.get(url)

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) return@withContext null
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null || body.contentLength() > MAX_BYTES) return@use null
                decode(body.bytes())?.also { cache.put(url, it) }
            }
        } catch (e: IOException) {
            null // fără imagine; titlul se vede oricum
        } catch (e: IllegalArgumentException) {
            null // adresă greșită
        }
    }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= TARGET_WIDTH) sample *= 2
        val sized = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sized)?.asImageBitmap()
    }
}
