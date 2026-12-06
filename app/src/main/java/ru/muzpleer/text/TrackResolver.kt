package ru.muzpleer.text

/** Сырые данные файла: теги (как их отдала система) и имя файла. */
data class RawTrack(
    val title: String?,
    val artist: String?,
    val album: String?,
    val fileName: String,
    val folder: String = "",
    val trackNo: Int = 0,
    val year: Int = 0,
)

/** Итог: исполнитель (null — не удалось определить) и название. */
data class Resolved(
    val title: String,
    val artist: String?,
    val album: String?,
    val trackNo: Int,
    val year: Int,
)

/** Сколько раз имя встречается в библиотеке: исполнитель повторяется, названия песен — редко. */
class ArtistIndex {
    private val counts = HashMap<String, Int>()
    fun add(name: String?, weight: Int = 1) {
        if (name.isNullOrBlank()) return
        val k = key(name)
        if (k.isNotEmpty()) counts[k] = (counts[k] ?: 0) + weight
    }

    fun count(name: String?) = if (name == null) 0 else counts[key(name)] ?: 0

    companion object {
        fun key(s: String) = s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() }
    }
}

object TrackResolver {
    private const val TAG_WEIGHT = 3

    fun resolveAll(raws: List<RawTrack>): List<Resolved> {
        val fixed = raws.map {
            it.copy(
                title = TextFix.fix(it.title),
                artist = TextFix.fix(it.artist),
                album = TextFix.fix(it.album),
                fileName = TextFix.fix(it.fileName),
                folder = TextFix.fix(it.folder),
            )
        }
        val index = ArtistIndex()
        for (r in fixed) {
            index.add(goodArtist(r.artist), TAG_WEIGHT)
            val sp = TitleParser.split(sourceOf(r))
            if (sp.left != null) {
                index.add(sp.left)
                index.add(sp.right)
            }
        }
        return fixed.map { resolveOne(it, index) }
    }

    private fun key(s: String) = ArtistIndex.key(s)

    private fun goodArtist(a: String?): String? =
        a?.let(TitleParser::clean)?.takeUnless(TitleParser::isMissing)

    /** Система подставляет имя файла в название, если тега нет. */
    private fun tagTitle(r: RawTrack): String? {
        val base = TitleParser.baseName(r.fileName)
        return r.title?.takeUnless { TitleParser.isMissing(it) || it == base || it == r.fileName }
    }

    private fun sourceOf(r: RawTrack) = tagTitle(r) ?: TitleParser.baseName(r.fileName)

    private fun resolveOne(r: RawTrack, index: ArtistIndex): Resolved {
        val base = TitleParser.baseName(r.fileName)
        val tagArtist = goodArtist(r.artist)
        val tagTitle = tagTitle(r)
        val album = r.album?.takeUnless(TitleParser::isMissing)

        if (tagArtist != null && tagTitle != null) {
            var title = TitleParser.clean(tagTitle)
            var artist = tagArtist
            val sp = TitleParser.split(title)
            if (sp.left != null && key(sp.left) == key(artist)) title = sp.right
            else if (sp.left != null && key(sp.right) == key(artist)) title = sp.left
            // Перепутанные теги: «название» — известный исполнитель, а «исполнитель» больше нигде не встречается.
            if (index.count(title) >= 2 * TAG_WEIGHT && index.count(artist) <= TAG_WEIGHT + 1) {
                val tmp = title; title = artist; artist = tmp
            }
            return Resolved(title.ifBlank { base }, artist, album, r.trackNo, r.year)
        }

        val sp = TitleParser.split(tagTitle ?: base)
        val track = if (r.trackNo > 0) r.trackNo else sp.track
        val year = if (r.year > 0) r.year else sp.year

        if (tagArtist != null) {
            val title = when {
                sp.left == null -> sp.right
                key(sp.right) == key(tagArtist) -> sp.left
                else -> sp.right
            }
            return Resolved(title.ifBlank { base }, tagArtist, album, track, year)
        }
        if (sp.left != null) {
            val (artist, title) = pickSides(sp.left, sp.right, r.folder, index)
            return Resolved(title, artist, album, track, year)
        }
        return Resolved(sp.right.ifBlank { base }, null, album, track, year)
    }

    /** Где исполнитель: слева или справа от тире. По умолчанию — слева. */
    private fun pickSides(left: String, right: String, folder: String, index: ArtistIndex): Pair<String, String> {
        val fk = key(folder)
        val lk = key(left)
        val rk = key(right)
        val inL = lk.length >= 2 && fk.contains(lk)
        val inR = rk.length >= 2 && fk.contains(rk)
        if (inL && !inR) return left to right
        if (inR && !inL) return right to left
        val lc = index.count(left)
        val rc = index.count(right)
        if (rc >= 3 && rc >= lc + 2) return right to left
        return left to right
    }
}
