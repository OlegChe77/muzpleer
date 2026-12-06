package ru.muzpleer.lyrics

import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Простой GET для поиска слов. Нет связи — [IOException]; 404 — null. */
internal object Http {
    private const val UA = "MuzPleer/1.0 (Android music player)"

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun get(url: String, accept: String = "application/json", referer: String? = null): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 7000
            c.readTimeout = 10000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA) // с браузерным заголовком Cloudflare (Genius) отвечает 403
            c.setRequestProperty("Accept", accept)
            if (referer != null) c.setRequestProperty("Referer", referer)
            val code = c.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw IOException("HTTP $code")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: FileNotFoundException) {
            return null
        } finally {
            c.disconnect()
        }
    }
}
