package ru.muzpleer.data

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

/** [badge] и [color] — свой значок станции: 1–2 знака из названия на кружке, цвет близок к цветам станции. */
data class Station(val id: String, val name: String, val badge: String, val color: Long, val url: String)

/**
 * Русские радиостанции, популярные — выше. Только https: обычный http Android по умолчанию блокирует.
 * Адреса — открытые потоки самих станций; если станция замолчала, менять здесь.
 */
object Radio {
    const val PREFIX = "radio:"

    val STATIONS = listOf(
        Station("rusradio", "Русское Радио", "РР", 0xFFD81E2C, "https://rusradio.hostingradio.ru/rusradio96.aacp"),
        Station("europaplus", "Европа Плюс", "ЕП", 0xFF1957EA, "https://ep256.hostingradio.ru:8052/europaplus256.mp3"),
        Station("avtoradio", "Авторадио", "АР", 0xFF3E6E9F, "https://pub0201.101.ru/stream/air/aac/64/100"),
        Station("dorognoe", "Дорожное радио", "ДР", 0xFFF8CB46, "https://dorognoe.hostingradio.ru/dorognoe"),
        Station("retrofm", "Ретро FM", "РЕ", 0xFFD4007F, "https://retro.hostingradio.ru:8043/retro256.mp3"),
        Station("shanson", "Радио Шансон", "Ш", 0xFF253064, "https://chanson.hostingradio.ru:8041/chanson256.mp3"),
        Station("vanya", "Радио Ваня", "В", 0xFFC62828, "https://icecast-radiovanya.cdnvideo.ru/radiovanya"),
        Station("humor", "Юмор FM", "Ю", 0xFFFFDD00, "https://pub0201.101.ru/stream/air/aac/64/102"),
        Station("newradio", "Новое Радио", "НР", 0xFF6947F9, "https://stream.newradio.ru/novoe96.aacp"),
        Station("dacha", "Радио Дача", "Д", 0xFF0A78B0, "https://listen.vdfm.ru:8000/dacha"),
        Station("hitfm", "Хит FM", "Х", 0xFFE5173F, "https://hitfm.hostingradio.ru/hitfm96.aacp"),
        Station("dfm", "DFM", "D", 0xFF17161A, "https://dfm.hostingradio.ru/dfm96.aacp"),
        Station("record", "Радио Рекорд", "РК", 0xFFFF6000, "https://radiorecord.hostingradio.ru/rr_main96.aacp"),
        Station("energy", "Радио Energy", "E", 0xFF003399, "https://pub0201.101.ru/stream/air/aac/64/99"),
        Station("nashe", "Наше Радио", "Н", 0xFFE3000B, "https://nashe1.hostingradio.ru/nashe-256"),
        Station("rockfm", "Rock FM", "RF", 0xFF17161A, "https://nashe1.hostingradio.ru/rock-256"),
        Station("maximum", "Радио Maximum", "MX", 0xFFFFCC00, "https://maximum.hostingradio.ru/maximum96.aacp"),
        Station("radio7", "Радио 7 на семи холмах", "7", 0xFFFF641E, "https://radio7server.streamr.ru:8040/radio7256.mp3"),
        Station("romantika", "Радио Романтика", "РМ", 0xFFFD7699, "https://pub0201.101.ru/stream/air/aac/64/101"),
        Station("montecarlo", "Монте-Карло", "МК", 0xFF8E1B2E, "https://montecarlo.hostingradio.ru/montecarlo96.aacp"),
        Station("relax", "Relax FM", "RL", 0xFF1F5D54, "https://pub0201.101.ru/stream/air/aac/64/200"),
        Station("jazz", "Радио Джаз", "ДЖ", 0xFFD20000, "https://nashe1.hostingradio.ru/jazz-128.mp3"),
        Station("deti", "Детское радио", "ДЕ", 0xFF2F63E6, "https://pub0201.101.ru/stream/air/aac/64/199"),
        Station("mayak", "Маяк", "М", 0xFFC4202B, "https://icecast-vgtrk.cdnvideo.ru/mayakfm_mp3_192kbps"),
        Station("vestifm", "Вести ФМ", "ВФ", 0xFF1C3F7C, "https://icecast-vgtrk.cdnvideo.ru/vestifm_mp3_192kbps"),
        Station("kp", "Комсомольская правда", "КП", 0xFF0071BB, "https://kpradio.hostingradio.ru:8000/russia.radiokp128.mp3"),
    )

    /** Что сейчас звучит на станции (из потока); заполняет сервис. */
    val song = MutableStateFlow<String?>(null)

    fun isRadio(key: String?) = key?.startsWith(PREFIX) == true

    /** Станции — такая же очередь, как песни: «дальше» и «назад» переключают станцию. */
    val tracks: List<Track> by lazy {
        STATIONS.map {
            Track(
                key = PREFIX + it.id, id = -1, uri = Uri.parse(it.url), title = it.name, artist = "Радио", album = "",
                albumId = -1, durationMs = 0, folder = "", folderPath = "", trackNo = 0, year = 0, dateAdded = 0,
            )
        }
    }
}
