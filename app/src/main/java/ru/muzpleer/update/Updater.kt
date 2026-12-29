package ru.muzpleer.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Обновление с GitHub. К релизу приложены `VERSION` (номер сборки, он же versionCode) и `MuzPleer.zip` с APK.
 * Сравниваем номера сборок, а не «1.0»: название версии пока не меняется.
 * Подпись проверяет сам Android: чужой APK поверх установленного не встанет.
 */
object Updater {
    private const val BASE = "https://github.com/OlegChe77/muzpleer/releases/latest/download/"

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Latest : State
        data class Available(val code: Long) : State
        data class Loading(val percent: Int) : State
        data object Ready : State
        data class Failed(val text: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)

    fun current(ctx: Context): Long = PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun parseVersion(text: String?): Long? = text?.trim()?.takeIf { it.length in 1..9 }?.toLongOrNull()

    private fun apk(ctx: Context) = File(File(ctx.cacheDir, "update").apply { mkdirs() }, "MuzPleer.apk")

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "MuzPleer")
        if (c.responseCode != 200) {
            c.disconnect()
            throw IOException("HTTP ${c.responseCode}")
        }
        return c
    }

    /** [manual] — по кнопке: тогда говорим и об ошибке. При запуске без связи молчим. */
    suspend fun check(ctx: Context, manual: Boolean) {
        val was = state.value
        if (was is State.Checking || was is State.Loading || was is State.Ready) return
        state.value = State.Checking
        state.value = withContext(Dispatchers.IO) {
            try {
                val c = open(BASE + "VERSION")
                val text = try { c.inputStream.use { it.readBytes().decodeToString() } } finally { c.disconnect() }
                val code = parseVersion(text) ?: throw IOException("VERSION")
                if (code > current(ctx)) State.Available(code) else {
                    apk(ctx).delete()
                    State.Latest
                }
            } catch (e: Exception) {
                if (manual) State.Failed("Не удалось проверить: нет связи с GitHub") else State.Idle
            }
        }
    }

    suspend fun download(ctx: Context) {
        if (state.value is State.Loading) return
        state.value = State.Loading(0)
        state.value = withContext(Dispatchers.IO) {
            val file = apk(ctx)
            try {
                val c = open(BASE + "MuzPleer.zip")
                try {
                    val total = c.contentLengthLong
                    c.inputStream.use { raw ->
                        val counted = Counting(raw) { n -> if (total > 0) state.value = State.Loading((n * 100 / total).toInt().coerceIn(0, 100)) }
                        if (!extractApk(counted, file)) throw IOException("В архиве нет APK")
                    }
                } finally {
                    c.disconnect()
                }
                if (isNewer(ctx, file)) State.Ready else {
                    file.delete()
                    State.Failed("Скачанный файл не подошёл, попробуйте позже")
                }
            } catch (e: Exception) {
                file.delete()
                State.Failed("Не удалось скачать обновление")
            }
        }
        if (state.value == State.Ready) install(ctx)
    }

    private fun isNewer(ctx: Context, file: File): Boolean {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA) ?: return false
        return info.packageName == ctx.packageName && PackageInfoCompat.getLongVersionCode(info) > current(ctx)
    }

    /** Открывает системную установку; если установка из МузПлеера ещё не разрешена, Android сам об этом спросит. */
    fun install(ctx: Context) {
        try {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk(ctx))
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        } catch (e: Exception) {
            state.value = State.Failed("Не удалось открыть установку")
        }
    }

    fun extractApk(input: InputStream, out: File): Boolean {
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: return false
                if (e.isDirectory || !e.name.endsWith(".apk", ignoreCase = true)) continue
                out.outputStream().use { zip.copyTo(it) }
                return true
            }
        }
    }

    private class Counting(private val src: InputStream, private val onCount: (Long) -> Unit) : InputStream() {
        private var n = 0L
        private var told = 0L
        private fun add(k: Int) {
            if (k <= 0) return
            n += k
            if (n - told > 50_000) { told = n; onCount(n) }
        }

        override fun read(): Int = src.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = src.read(b, off, len).also(::add)
        override fun close() = src.close()
    }
}
