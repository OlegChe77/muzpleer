package ru.muzpleer.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Теги файла, прочитанные самим плеером (для MediaStore это делает система). */
data class FoundTags(
    val title: String?, val artist: String?, val album: String?, val durationMs: Long, val trackNo: Int, val year: Int,
)

/** Песня, найденная обходом папок. [tags] = null — теги ещё не прочитаны, название берётся из имени файла. */
data class FoundFile(val uri: String, val path: String, val size: Long, val mtime: Long, val tags: FoundTags?)

/**
 * Музыка мимо каталога Android: магнитолы часто не заносят USB-флешки в MediaStore.
 * Обходим съёмные диски напрямую (нужен доступ к файлам) и папки, выбранные через систему.
 * Прочитанные теги хранятся в `filesDir/scan.tsv`, чтобы второй запуск был быстрым.
 */
object FolderScan {
    data class State(val running: Boolean = false, val found: Int = 0, val tagged: Int = 0)

    val state = MutableStateFlow(State())

    private val AUDIO = setOf("mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "opus", "wav", "mka", "amr")
    private val SKIP_DIRS = setOf("android", "lost.dir", "system volume information", "\$recycle.bin", "found.000")
    private const val MAX_DEPTH = 14

    fun isAudio(name: String) = !name.startsWith(".") && name.substringAfterLast('.', "").lowercase() in AUDIO
    fun skipDir(name: String) = name.startsWith(".") || name.lowercase() in SKIP_DIRS

    /** Можно ли читать файлы напрямую: до Android 11 хватает доступа к музыке, дальше нужен «Доступ ко всем файлам». */
    fun hasAccess(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    // ---------- где искать ----------

    /** Точки подключения съёмных дисков из текста /proc/self/mounts. */
    fun parseMounts(text: String): List<String> {
        val usb = Regex("""^/mnt/(media_rw/[^/]+|[^/]*(usb|udisk|sdcard|extsd|ext_sd|external|otg|sda|sdb)[^/]*)(/[^/]+)?$""", RegexOption.IGNORE_CASE)
        return text.lineSequence()
            .mapNotNull { it.split(' ').getOrNull(1) }
            .map { it.replace("\\040", " ") }
            .filter { p ->
                if (p.startsWith("/storage/")) p.substring(9).substringBefore('/') !in setOf("emulated", "self", "enc_emulated", "")
                else usb.matches(p)
            }
            .distinct().toList()
    }

    /**
     * Без повторов: раздел внутри другого пути и служебный двойник /mnt/media_rw/X для /storage/X.
     * Просто одинаковые имена — не повтор: у разных USB-входов разделы часто называются одинаково.
     */
    fun distinctRoots(paths: List<String>): List<String> {
        val out = ArrayList<String>()
        for (p in paths.map { it.trimEnd('/') }.sortedBy { if (it.startsWith("/storage/")) 0 else 1 }) {
            val twin = p.startsWith("/mnt/media_rw/")
            if (out.any { p == it || p.startsWith("$it/") || (twin && it == "/storage/" + p.substringAfterLast('/')) }) continue
            out += p
        }
        return out
    }

    /** Подключён ли съёмный диск (даже если читать его пока нельзя). */
    fun hasRemovable(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(StorageManager::class.java).storageVolumes.any {
            it.isRemovable && it.state in setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
        }
    }.getOrDefault(false) || mountsText().let { parseMounts(it).isNotEmpty() }

    private fun mountsText() = runCatching { File("/proc/self/mounts").readText() }.getOrDefault("")

    private fun roots(ctx: Context): List<File> {
        if (!hasAccess()) return emptyList()
        val paths = ArrayList<String>()
        runCatching {
            for (v in ctx.getSystemService(StorageManager::class.java).storageVolumes) {
                if (v.isPrimary) continue
                val dir = if (Build.VERSION.SDK_INT >= 30) v.directory?.path
                else runCatching { v.javaClass.getMethod("getPath").invoke(v) as? String }.getOrNull()
                if (dir != null) paths += dir
            }
        }
        runCatching { ctx.getExternalFilesDirs(null).drop(1).forEach { d -> d?.path?.substringBefore("/Android/")?.let { paths += it } } }
        runCatching {
            File("/storage").listFiles()?.forEach { if (it.name !in setOf("emulated", "self", "enc_emulated")) paths += it.path }
        }
        paths += parseMounts(mountsText())
        val seen = HashSet<String>()
        // Сначала отбрасываем нечитаемые: иначе они вытеснят рабочий путь к тому же диску.
        val readable = paths.distinct().filter { !File(it).listFiles().isNullOrEmpty() }
        return distinctRoots(readable).map(::File).filter {
            val real = runCatching { it.canonicalPath }.getOrDefault(it.path)
            // Ссылка на память самого устройства: эти песни уже есть в каталоге Android.
            !real.startsWith("/storage/emulated") && !real.startsWith("/data/") && seen.add(real)
        }
    }

    /** Папки, выбранные через системное окно. */
    fun trees(ctx: Context): List<Uri> = ctx.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }

    fun addTree(ctx: Context, uri: Uri) = ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun removeTree(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** «ABCD-1234:Музыка/Рок» → «/storage/ABCD-1234/Музыка/Рок»: путь для показа и поиска повторов. */
    fun docPath(docId: String): String {
        val vol = docId.substringBefore(':')
        val rel = docId.substringAfter(':', "").trim('/')
        val base = if (vol == "primary") "/storage/emulated/0" else "/storage/$vol"
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    // ---------- обход ----------

    private fun walk(root: File): List<FoundFile> = walkFiles(root).map {
        FoundFile(Uri.fromFile(it).toString(), it.path, it.length(), it.lastModified(), null)
    }

    /** Один и тот же диск, подключённый по двум путям: одинаковые файлы с одинаковыми размерами. */
    fun signature(root: String, files: List<FoundFile>): Set<String> = files.mapTo(HashSet()) { it.path.removePrefix(root) + "|" + it.size }

    fun walkFiles(root: File): List<File> {
        val out = ArrayList<File>()
        val seen = HashSet<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.add(root to 0)
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            if (!seen.add(runCatching { dir.canonicalPath }.getOrDefault(dir.path))) continue
            val kids = dir.listFiles() ?: continue
            if (depth > 0 && kids.any { it.name == ".nomedia" }) continue
            for (f in kids) {
                if (f.isDirectory) {
                    if (depth < MAX_DEPTH && !skipDir(f.name)) stack.add(f to depth + 1)
                } else if (isAudio(f.name)) {
                    out += f
                }
            }
        }
        return out
    }

    private fun walkTree(ctx: Context, tree: Uri): List<FoundFile> {
        val out = ArrayList<FoundFile>()
        val stack = ArrayDeque<Pair<String, Int>>()
        stack.add(DocumentsContract.getTreeDocumentId(tree) to 0)
        val cols = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
        while (stack.isNotEmpty()) {
            val (id, depth) = stack.removeLast()
            runCatching {
                ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val child = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (c.getString(2) == Document.MIME_TYPE_DIR) {
                            if (depth < MAX_DEPTH && !skipDir(name)) stack.add(child to depth + 1)
                        } else if (isAudio(name)) {
                            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child).toString()
                            val path = docPath(child).let { if (it.endsWith("/$name")) it else "$it/$name" }
                            out += FoundFile(uri, path, c.getLong(3), c.getLong(4), null)
                        }
                    }
                }
            }
        }
        return out
    }

    /** null — файл не прочитался (выдернули флешку, повреждён): в кэш не пишем, попробуем в другой раз. */
    private fun readTags(ctx: Context, f: FoundFile): FoundTags? {
        val mmr = MediaMetadataRetriever()
        try {
            if (f.uri.startsWith("file:")) mmr.setDataSource(f.path) else mmr.setDataSource(ctx, Uri.parse(f.uri))
            fun s(key: Int) = mmr.extractMetadata(key)?.takeIf { it.isNotBlank() }
            fun n(key: Int) = s(key)?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() } ?: 0
            return FoundTags(
                title = s(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = s(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: s(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = s(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = s(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                trackNo = n(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER) % 1000,
                year = n(MediaMetadataRetriever.METADATA_KEY_YEAR),
            )
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { mmr.release() }
        }
    }

    // ---------- кэш ----------

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "scan.tsv")

    fun encode(files: List<FoundFile>): String = buildString {
        fun esc(s: String?) = s.orEmpty().replace(Regex("[\\t\\r\\n]"), " ")
        for (f in files) {
            val t = f.tags ?: continue
            if ('\t' in f.path || '\n' in f.path) continue
            append(f.uri).append('\t').append(f.path).append('\t').append(f.size).append('\t').append(f.mtime).append('\t')
            append(esc(t.title)).append('\t').append(esc(t.artist)).append('\t').append(esc(t.album)).append('\t')
            append(t.durationMs).append('\t').append(t.trackNo).append('\t').append(t.year).append('\n')
        }
    }

    fun decode(text: String): List<FoundFile> = text.lineSequence().mapNotNull { line ->
        val c = line.split('\t')
        if (c.size != 10) return@mapNotNull null
        FoundFile(
            c[0], c[1], c[2].toLongOrNull() ?: return@mapNotNull null, c[3].toLongOrNull() ?: 0,
            FoundTags(
                c[4].ifEmpty { null }, c[5].ifEmpty { null }, c[6].ifEmpty { null },
                c[7].toLongOrNull() ?: 0, c[8].toIntOrNull() ?: 0, c[9].toIntOrNull() ?: 0,
            ),
        )
    }.toList()

    private fun readCache(ctx: Context) = runCatching { decode(cacheFile(ctx).readText()) }.getOrDefault(emptyList())

    private fun writeCache(ctx: Context, files: List<FoundFile>) {
        runCatching {
            val tmp = File(ctx.filesDir, "scan.tmp")
            tmp.writeText(encode(files))
            tmp.renameTo(cacheFile(ctx))
        }
    }

    /** Песни прошлого обхода с тех дисков, что подключены сейчас. Быстро: сами папки не обходим. */
    fun cached(ctx: Context): List<FoundFile> {
        val all = readCache(ctx)
        if (all.isEmpty()) return all
        val roots = roots(ctx).map { it.path + "/" }
        val trees = trees(ctx).map { it.toString() }
        return all.filter { f -> if (f.uri.startsWith("file:")) roots.any { f.path.startsWith(it) } else trees.any { f.uri.startsWith("$it/") } }
    }

    /** Полный обход: сразу отдаёт список по именам файлов, потом по мере чтения тегов — уточнённый. */
    suspend fun scan(ctx: Context, onUpdate: suspend (List<FoundFile>) -> Unit) = withContext(Dispatchers.IO) {
        state.value = State(running = true)
        try {
            val cache = readCache(ctx)
            val known = cache.associateBy { it.uri }
            val byPath = LinkedHashMap<String, FoundFile>()
            val disks = ArrayList<Set<String>>()
            for (r in roots(ctx)) {
                currentCoroutineContext().ensureActive()
                val files = walk(r)
                val sign = signature(r.path, files)
                if (sign.isEmpty() || sign in disks) continue
                disks += sign
                files.forEach { byPath.putIfAbsent(it.path, it) }
            }
            for (t in trees(ctx)) {
                currentCoroutineContext().ensureActive()
                walkTree(ctx, t).forEach { byPath.putIfAbsent(it.path, it) }
            }
            val list = byPath.values.map { f ->
                known[f.uri]?.takeIf { it.size == f.size && it.mtime == f.mtime } ?: f
            }.toMutableList()
            state.value = State(true, list.size, list.count { it.tags != null })
            onUpdate(list.toList())

            // Отключённые сейчас флешки из кэша не выбрасываем: вставят снова — теги уже прочитаны.
            val present = list.mapTo(HashSet()) { it.uri }
            val away = cache.filter { it.uri !in present }.takeLast(30_000)
            var shown = SystemClock.elapsedRealtime()
            var saved = shown
            var dirty = false
            try {
                for (i in list.indices) {
                    if (list[i].tags != null) continue
                    currentCoroutineContext().ensureActive()
                    list[i] = list[i].copy(tags = readTags(ctx, list[i]) ?: continue)
                    dirty = true
                    val now = SystemClock.elapsedRealtime()
                    if (now - shown > 4000) {
                        state.value = State(true, list.size, i + 1)
                        onUpdate(list.toList())
                        shown = SystemClock.elapsedRealtime()
                    }
                    if (now - saved > 20_000) {
                        writeCache(ctx, away + list)
                        saved = SystemClock.elapsedRealtime()
                    }
                }
            } finally {
                if (dirty) writeCache(ctx, away + list)
            }
            if (dirty) onUpdate(list.toList())
        } finally {
            state.value = state.value.copy(running = false)
        }
    }

    /** Постоянный номер песни по пути. Больше 2^61 — с номерами MediaStore не пересечётся. */
    fun stableId(path: String): Long {
        val d = MessageDigest.getInstance("MD5").digest(path.toByteArray())
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (d[i].toLong() and 0xFF)
        return (v and ((1L shl 61) - 1)) or (1L shl 61)
    }
}
