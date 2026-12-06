package ru.muzpleer.lyrics

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import ru.muzpleer.data.NO_ARTIST
import ru.muzpleer.data.Track
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Откуда слова. [id] пишется в кэш — не менять. */
enum class LyricsSource(val id: String, val label: String) {
    File("file", ".lrc у песни"),
    Tags("tags", "из тегов"),
    LrcLib("lrclib", "lrclib.net"),
    NetEase("netease", "music.163.com"),
    Genius("genius", "genius.com"),
}

/** Поиск в интернете: закончен / идёт сейчас / поищу ещё позже. */
enum class Search { Done, Now, Later }

sealed interface LyricsState {
    data object Off : LyricsState
    data object Loading : LyricsState
    /** Слов пока нет. [offline] — интернет не ответил, [noFileAccess] — .lrc рядом с песней не прочитать. */
    data class None(val offline: Boolean, val noFileAccess: Boolean, val search: Search) : LyricsState
    data class Ready(val lyrics: Lyrics, val source: LyricsSource, val search: Search) : LyricsState
}

/**
 * Где взять слова: .lrc рядом с песней → теги файла → кэш (`filesDir/lyrics/<md5>.lrc`) → интернет
 * ([LyricsSearch]). «Не найдено» не запоминается — ищем при каждом включении песни.
 */
object LyricsRepo {
    /** Что есть без интернета. [query] = null — искать в сети нечего (нет названия). */
    class Local(val lyrics: Lyrics?, val source: LyricsSource?, val noFileAccess: Boolean, val query: Query?)

    private val SRC = Regex("""^\[src:(\w+)]\s*$""", RegexOption.MULTILINE)

    /** Есть ли доступ ко всем файлам (на Android 11+ без него .lrc не прочитать). */
    fun hasFileAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    fun local(ctx: Context, t: Track): Local {
        val path = filePath(ctx, t)
        var own: Pair<Lyrics, LyricsSource>? = path?.let { p -> lrcFile(p)?.let { it to LyricsSource.File } }
        if (own == null) {
            own = runCatching {
                ctx.contentResolver.openFileDescriptor(t.uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).channel.use { TagLyrics.read(ChannelSource(it)) }
                }
            }.getOrNull()?.let { it to LyricsSource.Tags }
        }
        val noAccess = path != null && !hasFileAccess()
        val q = query(t)
        if (own?.first?.synced == true || q == null) return Local(own?.first, own?.second, noAccess, q)

        val cached = cacheFile(ctx, t)?.let { f -> runCatching { f.readText() }.getOrNull() }?.let { text ->
            val src = SRC.find(text)?.groupValues?.get(1)
                ?.let { id -> LyricsSource.entries.firstOrNull { it.id == id } } ?: LyricsSource.LrcLib
            Lrc.parse(text)?.let { it to src }
        }
        val best = when {
            cached != null && (cached.first.synced || own == null) -> cached
            else -> own
        }
        return Local(best?.first, best?.second, noAccess, q)
    }

    /** Поиск в интернете; найденное — в кэш (тайминг заменяет обычный текст, не наоборот). */
    fun online(ctx: Context, t: Track, q: Query, needSynced: Boolean): LyricsSearch.Result {
        val r = LyricsSearch.run(q.artist, q.title, t.album.takeIf { q.artist != null }, t.durationMs, needSynced)
        val hit = r.hit ?: return r
        val lyrics = Lrc.parse(hit.text) ?: return r.copy(hit = null, source = null)
        val f = cacheFile(ctx, t) ?: return r
        runCatching {
            val old = if (f.exists()) Lrc.parse(f.readText()) else null
            if (old == null || !old.synced || lyrics.synced) f.writeText("[src:${r.source!!.id}]\n" + Lrc.format(lyrics))
            File(f.parentFile, f.nameWithoutExtension + ".none").delete() // от прошлых версий
        }
        return r
    }

    private fun query(t: Track): Query? {
        val artist = t.artist.takeIf { it != NO_ARTIST && it.isNotBlank() }
        val title = t.title.takeIf { it.isNotBlank() && it != "Без названия" } ?: return null
        return Query(artist, title)
    }

    private fun cacheFile(ctx: Context, t: Track): File? {
        val q = query(t) ?: return null
        val dir = File(ctx.filesDir, "lyrics").apply { mkdirs() }
        return File(dir, md5("${q.artist?.lowercase()}|${q.title.lowercase()}|${t.durationMs / 1000}") + ".lrc")
    }

    private fun filePath(ctx: Context, t: Track): String? {
        if (t.uri.scheme == "file") return t.uri.path
        if (t.id < 0) return null
        return runCatching {
            ctx.contentResolver.query(
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, t.id),
                arrayOf(MediaStore.Audio.Media.DATA), null, null, null,
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    private fun lrcFile(audioPath: String): Lyrics? {
        val base = audioPath.substringBeforeLast('.')
        for (ext in listOf(".lrc", ".LRC", ".Lrc")) {
            val f = File(base + ext)
            val bytes = runCatching { if (f.isFile && f.length() < 1_000_000) f.readBytes() else null }.getOrNull() ?: continue
            Lrc.parse(Lrc.decode(bytes))?.let { return it }
        }
        return null
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
