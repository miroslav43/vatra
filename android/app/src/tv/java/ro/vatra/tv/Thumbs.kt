package ro.vatra.tv

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import ro.vatra.app.VatraApp
import java.io.File
import java.io.IOException

/**
 * Imaginile video-urilor și ale canalelor, de la YouTube. Client separat de Net, ca tokenul dispozitivului să nu
 * plece niciodată spre alt server; adresele nu se loghează.
 */
object Thumbs {

    private const val MEMORY_BYTES = 24 * 1024 * 1024
    private const val DISK_BYTES = 20L * 1024 * 1024
    private const val TARGET_WIDTH = 480

    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private val client by lazy {
        OkHttpClient.Builder().cache(Cache(File(VatraApp.instance.cacheDir, "thumbs"), DISK_BYTES)).build()
    }

    fun cached(url: String?): ImageBitmap? = url?.let(memory::get)

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes()?.let(::decode) else null
            }
        } catch (e: IOException) {
            null      // rămâne cardul fără imagine
        } catch (e: IllegalArgumentException) {
            null      // adresă greșită
        }
    }?.also { memory.put(url, it) }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_WIDTH) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    }
}

/** Imaginea unui card; până vine (sau dacă lipsește), un fundal liniștit. */
@Composable
fun Thumb(url: String?, modifier: Modifier = Modifier) {
    val image by produceState(Thumbs.cached(url), url) {
        value = Thumbs.cached(url) ?: url?.let { Thumbs.load(it) }
    }
    Box(modifier.background(TvColors.CardHigh)) {
        image?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}
