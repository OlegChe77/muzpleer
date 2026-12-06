package ru.muzpleer.data

import android.content.ContentUris
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession

fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(key)
    .setUri(uri)
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(if (albumId > 0) ContentUris.withAppendedId(Library.ALBUM_ART, albumId) else null)
            .build(),
    )
    .build()

/** Сохранённая очередь: восстанавливается в приложении, с наушников, виджета и плитки. */
object QueueStore {
    fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("player", Context.MODE_PRIVATE)

    fun hasSaved(ctx: Context) = !prefs(ctx).getString("q", null).isNullOrEmpty()

    /** Очередь из сохранённых id; null, если сохранять было нечего. */
    suspend fun restore(ctx: Context): MediaSession.MediaItemsWithStartPosition? {
        val p = prefs(ctx)
        val ids = p.getString("q", null)?.split(',')?.filter { it.isNotEmpty() } ?: return null
        val byKey = Library.load(ctx).associateBy { it.key }
        val items = ids.mapNotNull { byKey[it] }
        if (items.isEmpty()) return null
        val savedKey = ids.getOrNull(p.getInt("qi", 0))
        val start = items.indexOfFirst { it.key == savedKey }
        return MediaSession.MediaItemsWithStartPosition(
            items.map { it.toMediaItem() },
            start.coerceAtLeast(0),
            if (start >= 0) p.getLong("qp", 0) else 0,
        )
    }
}
