package ru.muzpleer.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Обложки из файлов, с кэшем по альбому. */
object Artwork {
    private const val SIZE = 320
    private val cache = LruCache<String, ImageBitmap>(80)
    private val missing = HashSet<String>()

    private fun keyOf(t: Track) = if (t.albumId > 0) "a${t.albumId}" else t.key

    fun cached(t: Track): ImageBitmap? = cache.get(keyOf(t))

    suspend fun load(ctx: Context, t: Track): ImageBitmap? {
        val k = keyOf(t)
        cache.get(k)?.let { return it }
        synchronized(missing) { if (k in missing) return null }
        val bmp = withContext(Dispatchers.IO) { runCatching { read(ctx, t) }.getOrNull() }
        if (bmp == null) {
            synchronized(missing) { missing += k }
            return null
        }
        return bmp.asImageBitmap().also { cache.put(k, it) }
    }

    fun forget() {
        cache.evictAll()
        synchronized(missing) { missing.clear() }
    }

    private fun read(ctx: Context, t: Track): Bitmap? {
        if (t.uri.scheme == "https") return null // радио: обложки нет, а поток качать незачем
        if (Build.VERSION.SDK_INT >= 29 && t.uri.scheme == "content") {
            runCatching { return ctx.contentResolver.loadThumbnail(t.uri, Size(SIZE, SIZE), null) }
        }
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, t.uri)
            val bytes = mmr.embeddedPicture ?: return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            while (opts.outWidth / (sample * 2) >= SIZE && opts.outHeight / (sample * 2) >= SIZE) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            runCatching { mmr.release() }
        }
    }
}

@Composable
fun rememberArtwork(track: Track?): ImageBitmap? {
    val ctx = LocalContext.current
    val art by produceState(initialValue = track?.let(Artwork::cached), track?.key) {
        value = track?.let { Artwork.load(ctx, it) }
    }
    return art
}
