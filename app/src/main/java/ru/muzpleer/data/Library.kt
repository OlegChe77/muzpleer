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
    /** Ключ в очереди плеера: id песни, «ext:…» для файлов из других приложений, «radio:…» для станций. */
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

/** Строка библиотеки до разбора названий: из MediaStore или с флешки ([FolderScan]). */
class SongRow(
    val id: Long, val uri: Uri, val title: String?, val artist: String?, val album: String?, val albumId: Long,
    val duration: Long, val name: String, val path: String, val track: Int, val year: Int, val added: Long,
)

object Library {
    val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")

    /** Быстрая загрузка: каталог Android и то, что запомнено о подключённых флешках. */
    suspend fun load(ctx: Context): List<Track> = withContext(Dispatchers.IO) { build(media(ctx), FolderScan.cached(ctx)) }

    suspend fun media(ctx: Context): List<SongRow> = withContext(Dispatchers.IO) {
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
        val rows = ArrayList<SongRow>()
        ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null, null)?.use { c ->
            while (c.moveToNext()) {
                rows += SongRow(
                    id = c.getLong(0),
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)),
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
        rows
    }

    /** Песни с флешек, которых нет в каталоге Android. Короче 10 с не берём, как и из MediaStore. */
    private fun foundRows(media: List<SongRow>, found: List<FoundFile>): List<SongRow> {
        if (found.isEmpty()) return emptyList()
        val known = media.mapTo(HashSet()) { it.path }
        return found.mapNotNull { f ->
            val t = f.tags
            if (f.path in known || (t != null && t.durationMs in 1..9_999)) return@mapNotNull null
            val folder = f.path.substringBeforeLast('/', "")
            SongRow(
                id = FolderScan.stableId(f.path), uri = Uri.parse(f.uri), title = t?.title, artist = t?.artist, album = t?.album,
                albumId = -FolderScan.stableId("$folder|${t?.album.orEmpty()}"),
                duration = t?.durationMs ?: 0, name = f.path.substringAfterLast('/'), path = f.path,
                track = t?.trackNo ?: 0, year = t?.year ?: 0, added = f.mtime / 1000,
            )
        }
    }

    fun build(media: List<SongRow>, found: List<FoundFile>): List<Track> {
        val rows = media + foundRows(media, found)
        val folders = rows.map { it.path.substringBeforeLast('/', "") }
        val resolved = TrackResolver.resolveAll(
            rows.mapIndexed { i, r ->
                RawTrack(r.title, r.artist, r.album, r.name, folders[i].substringAfterLast('/'), r.track, r.year)
            },
        )
        return rows.mapIndexed { i, r ->
            val res = resolved[i]
            val folderPath = folders[i]
            Track(
                key = r.id.toString(),
                id = r.id,
                uri = r.uri,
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
