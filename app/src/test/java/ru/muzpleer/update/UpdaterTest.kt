package ru.muzpleer.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UpdaterTest {
    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    @Test fun `номер сборки`() {
        assertEquals(9L, Updater.parseVersion("9\n"))
        assertEquals(12L, Updater.parseVersion(" 12\r\n"))
        assertNull(Updater.parseVersion("<html>Not Found</html>"))
        assertNull(Updater.parseVersion(""))
        assertNull(Updater.parseVersion(null))
    }

    @Test fun `APK достаётся из архива`() {
        val apk = ByteArray(200_000) { (it * 31).toByte() }
        val out = File.createTempFile("muz", ".apk")
        try {
            assertTrue(Updater.extractApk(ByteArrayInputStream(zip("readme.txt" to byteArrayOf(1), "MuzPleer-1.0.apk" to apk)), out))
            assertArrayEquals(apk, out.readBytes())
            assertFalse(Updater.extractApk(ByteArrayInputStream(zip("readme.txt" to byteArrayOf(1))), out))
        } finally {
            out.delete()
        }
    }
}
