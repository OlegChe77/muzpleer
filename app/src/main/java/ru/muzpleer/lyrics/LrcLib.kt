package ru.muzpleer.lyrics

import org.json.JSONArray
import org.json.JSONObject
import ru.muzpleer.lyrics.Http.enc

/** lrclib.net (бесплатно, без ключа): слова с таймингом и обычные. */
object LrcLib {
    private const val BASE = "https://lrclib.net/api"

    /** Точный запрос /api/get. Без альбома — если [album] null, без длительности — если [sec] = 0. */
    fun get(q: Query, album: String?, sec: Int): Candidate? {
        val artist = q.artist ?: return null
        val url = buildString {
            append("$BASE/get?artist_name=").append(enc(artist))
            append("&track_name=").append(enc(q.title))
            if (!album.isNullOrBlank()) append("&album_name=").append(enc(album))
            if (sec > 0) append("&duration=").append(sec)
        }
        return Http.get(url)?.let { candidate(JSONObject(it)) }
    }

    /** Поиск по полям (название + исполнитель). */
    fun search(q: Query): List<Candidate> =
        list("$BASE/search?track_name=" + enc(q.title) + (q.artist?.let { "&artist_name=" + enc(it) } ?: ""))

    /** Поиск свободным текстом «исполнитель название». */
    fun searchText(text: String): List<Candidate> = list("$BASE/search?q=" + enc(text))

    private fun list(url: String): List<Candidate> {
        val arr = Http.get(url)?.let { JSONArray(it) } ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::candidate) }
    }

    private fun candidate(o: JSONObject): Candidate {
        fun s(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() }
        return Candidate(
            artist = s("artistName").orEmpty(),
            title = s("trackName") ?: s("name").orEmpty(),
            durationSec = o.optDouble("duration", 0.0).toInt(),
            synced = s("syncedLyrics"),
            plain = s("plainLyrics"),
            instrumental = o.optBoolean("instrumental"),
        )
    }
}
