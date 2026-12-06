package ru.muzpleer.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.muzpleer.text.RawTrack
import ru.muzpleer.text.TrackResolver

const val NO_ARTIST = "Неизвестный исполнитель"

data class Track(
    /** Ключ в очереди плеера: id из MediaStore или «ext:…» для файлов из других приложений. */
    val key: String,
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val folder: String,
    val folderPath: String,
    val trackNo: Int,
    val year: Int,
    val dateAdded: Long,
)

object Library {
    val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")

    suspend fun load(ctx: Context): List<Track> = withContext(Dispatchers.IO) {
        val proj = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val sel = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 10000"

        class Row(
            val id: Long, val title: String?, val artist: String?, val album: String?, val albumId: Long,
            val duration: Long, val name: String, val path: String, val track: Int, val year: Int, val added: Long,
        )

        val rows = ArrayList<Row>()
        ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null, null)?.use { c ->
            while (c.moveToNext()) {
                rows += Row(
                    id = c.getLong(0),
                    title = c.getString(1),
                    artist = c.getString(2),
                    album = c.getString(3),
                    albumId = c.getLong(4),
                    duration = c.getLong(5),
                    name = c.getString(6) ?: "",
                    path = c.getString(7) ?: "",
                    track = c.getInt(8) % 1000,
                    year = c.getInt(9),
                    added = c.getLong(10),
                )
            }
        }

        val folders = rows.map { it.path.substringBeforeLast('/', "") }
        val resolved = TrackResolver.resolveAll(
            rows.mapIndexed { i, r ->
                RawTrack(r.title, r.artist, r.album, r.name, folders[i].substringAfterLast('/'), r.track, r.year)
            },
        )
        rows.mapIndexed { i, r ->
            val res = resolved[i]
            val folderPath = folders[i]
            Track(
                key = r.id.toString(),
                id = r.id,
                uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, r.id),
                title = res.title,
                artist = res.artist ?: NO_ARTIST,
                album = res.album ?: folderPath.substringAfterLast('/').ifEmpty { "Без альбома" },
                albumId = r.albumId,
                durationMs = r.duration,
                folder = folderPath.substringAfterLast('/').ifEmpty { "/" },
                folderPath = folderPath,
                trackNo = res.trackNo,
                year = res.year,
                dateAdded = r.added,
            )
        }
    }
}
