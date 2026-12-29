package ru.muzpleer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FolderScanTest {
    @Test fun `флешки из списка подключённых дисков`() {
        val mounts = """
            /dev/root / ext4 ro 0 0
            /dev/fuse /storage/emulated fuse rw 0 0
            tmpfs /storage/self tmpfs rw 0 0
            tmpfs /storage tmpfs rw 0 0
            /dev/fuse /storage/1A2B-3C4D fuse rw 0 0
            /dev/block/vold/public:8,1 /mnt/media_rw/1A2B-3C4D vfat rw 0 0
            /dev/block/sda1 /mnt/usb_storage/USB\040DISK vfat rw 0 0
            /dev/block/sdb1 /mnt/udisk2 exfat rw 0 0
            tmpfs /mnt/runtime/default/emulated fuse rw 0 0
            tmpfs /mnt/user/0/emulated fuse rw 0 0
            tmpfs /mnt/vendor/persist ext4 rw 0 0
        """.trimIndent()
        assertEquals(
            listOf("/storage/1A2B-3C4D", "/mnt/media_rw/1A2B-3C4D", "/mnt/usb_storage/USB DISK", "/mnt/udisk2"),
            FolderScan.parseMounts(mounts),
        )
    }

    @Test fun `один диск по двум путям берётся один раз`() {
        assertEquals(
            listOf("/storage/1A2B-3C4D", "/mnt/usb1"),
            FolderScan.distinctRoots(listOf("/mnt/media_rw/1A2B-3C4D", "/storage/1A2B-3C4D/", "/mnt/usb1", "/mnt/usb1/part", "/storage/1A2B-3C4D")),
        )
        // Четыре USB-входа: одинаковые имена разделов — разные диски.
        val ports = listOf("/mnt/usb1/disk", "/mnt/usb2/disk")
        assertEquals(ports, FolderScan.distinctRoots(ports))
        assertEquals(listOf("/storage/usb1", "/storage/usb10"), FolderScan.distinctRoots(listOf("/storage/usb1", "/storage/usb10")))
    }

    @Test fun `что считается музыкой`() {
        assertTrue(FolderScan.isAudio("Песня.MP3"))
        assertTrue(FolderScan.isAudio("a.b.flac"))
        assertFalse(FolderScan.isAudio("._Песня.mp3")) // служебные файлы macOS
        assertFalse(FolderScan.isAudio("cover.jpg"))
        assertFalse(FolderScan.isAudio("mp3"))
        assertTrue(FolderScan.skipDir("Android") && FolderScan.skipDir("System Volume Information") && FolderScan.skipDir(".Trash"))
        assertFalse(FolderScan.skipDir("Музыка"))
    }

    @Test fun `обход папок`() {
        val root = Files.createTempDirectory("usb").toFile()
        try {
            fun put(path: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(path) }
            put("в корне.mp3"); put("Рок/Кино/Группа крови.flac"); put("Рок/cover.jpg"); put(".nomedia")
            put("Android/data/x.mp3"); put("Звуки/.nomedia"); put("Звуки/beep.mp3"); put(".Trash/old.mp3")
            val names = FolderScan.walkFiles(root).map { it.name }.sorted()
            assertEquals(listOf("Группа крови.flac", "в корне.mp3").sorted(), names)
            assertTrue(FolderScan.walkFiles(File(root, "нет такой")).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `тот же диск по другому пути узнаётся по содержимому`() {
        fun f(p: String, size: Long) = FoundFile("file://$p", p, size, 0, null)
        val a = FolderScan.signature("/storage/usb0", listOf(f("/storage/usb0/a.mp3", 1), f("/storage/usb0/b.mp3", 2)))
        assertEquals(a, FolderScan.signature("/mnt/usb0", listOf(f("/mnt/usb0/b.mp3", 2), f("/mnt/usb0/a.mp3", 1))))
        assertNotEquals(a, FolderScan.signature("/mnt/usb1", listOf(f("/mnt/usb1/a.mp3", 1), f("/mnt/usb1/b.mp3", 3))))
    }

    @Test fun `путь папки, выбранной через систему`() {
        assertEquals("/storage/1A2B-3C4D/Музыка/Рок", FolderScan.docPath("1A2B-3C4D:Музыка/Рок"))
        assertEquals("/storage/1A2B-3C4D", FolderScan.docPath("1A2B-3C4D:"))
        assertEquals("/storage/emulated/0/Music", FolderScan.docPath("primary:Music"))
    }

    @Test fun `кэш тегов читается обратно`() {
        val a = FoundFile("file:///storage/U/a.mp3", "/storage/U/a.mp3", 100, 5, FoundTags("Группа\tкрови", "Кино", null, 285_000, 1, 1988))
        val b = FoundFile("file:///storage/U/b.mp3", "/storage/U/b.mp3", 7, 6, null)
        val back = FolderScan.decode(FolderScan.encode(listOf(a, b)) + "битая строка\n")
        assertEquals(listOf(a.copy(tags = a.tags!!.copy(title = "Группа крови"))), back)
    }

    @Test fun `номер песни постоянный и не похож на номера системы`() {
        val x = FolderScan.stableId("/storage/U/a.mp3")
        assertEquals(x, FolderScan.stableId("/storage/U/a.mp3"))
        assertNotEquals(x, FolderScan.stableId("/storage/U/b.mp3"))
        assertTrue(x >= 1L shl 61)
        assertEquals(x, x.toString().toLong())
    }

    @Test fun `станции без повторов и только https`() {
        val s = Radio.STATIONS
        assertEquals(s.size, s.map { it.id }.toSet().size)
        assertEquals(s.size, s.map { it.url }.toSet().size)
        assertTrue(s.all { it.url.startsWith("https://") })
    }
}
