package ru.muzpleer.data

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

data class Station(val id: String, val name: String, val url: String)

/**
 * Русские радиостанции, популярные — выше. Только https: обычный http Android по умолчанию блокирует.
 * Адреса — открытые потоки самих станций; если станция замолчала, менять здесь.
 */
object Radio {
    const val PREFIX = "radio:"

    val STATIONS = listOf(
        Station("rusradio", "Русское Радио", "https://rusradio.hostingradio.ru/rusradio96.aacp"),
        Station("europaplus", "Европа Плюс", "https://ep256.hostingradio.ru:8052/europaplus256.mp3"),
        Station("avtoradio", "Авторадио", "https://pub0201.101.ru/stream/air/aac/64/100"),
        Station("dorognoe", "Дорожное радио", "https://dorognoe.hostingradio.ru/dorognoe"),
        Station("retrofm", "Ретро FM", "https://retro.hostingradio.ru:8043/retro256.mp3"),
        Station("shanson", "Радио Шансон", "https://chanson.hostingradio.ru:8041/chanson256.mp3"),
        Station("vanya", "Радио Ваня", "https://icecast-radiovanya.cdnvideo.ru/radiovanya"),
        Station("humor", "Юмор FM", "https://pub0201.101.ru/stream/air/aac/64/102"),
        Station("newradio", "Новое Радио", "https://stream.newradio.ru/novoe96.aacp"),
        Station("dacha", "Радио Дача", "https://listen.vdfm.ru:8000/dacha"),
        Station("hitfm", "Хит FM", "https://hitfm.hostingradio.ru/hitfm96.aacp"),
        Station("dfm", "DFM", "https://dfm.hostingradio.ru/dfm96.aacp"),
        Station("record", "Радио Рекорд", "https://radiorecord.hostingradio.ru/rr_main96.aacp"),
        Station("energy", "Радио Energy", "https://pub0201.101.ru/stream/air/aac/64/99"),
        Station("nashe", "Наше Радио", "https://nashe1.hostingradio.ru/nashe-256"),
        Station("rockfm", "Rock FM", "https://nashe1.hostingradio.ru/rock-256"),
        Station("maximum", "Радио Maximum", "https://maximum.hostingradio.ru/maximum96.aacp"),
        Station("radio7", "Радио 7 на семи холмах", "https://radio7server.streamr.ru:8040/radio7256.mp3"),
        Station("romantika", "Радио Романтика", "https://pub0201.101.ru/stream/air/aac/64/101"),
        Station("montecarlo", "Монте-Карло", "https://montecarlo.hostingradio.ru/montecarlo96.aacp"),
        Station("relax", "Relax FM", "https://pub0201.101.ru/stream/air/aac/64/200"),
        Station("jazz", "Радио Джаз", "https://nashe1.hostingradio.ru/jazz-128.mp3"),
        Station("deti", "Детское радио", "https://pub0201.101.ru/stream/air/aac/64/199"),
        Station("mayak", "Маяк", "https://icecast-vgtrk.cdnvideo.ru/mayakfm_mp3_192kbps"),
        Station("vestifm", "Вести ФМ", "https://icecast-vgtrk.cdnvideo.ru/vestifm_mp3_192kbps"),
        Station("kp", "Комсомольская правда", "https://kpradio.hostingradio.ru:8000/russia.radiokp128.mp3"),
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
