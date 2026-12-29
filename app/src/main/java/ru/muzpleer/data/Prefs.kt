package ru.muzpleer.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Настройки приложения. Общие для экрана и сервиса воспроизведения (один процесс). */
data class AppSettings(
    /** 0 — горчичная, 1 — ночная, 2 — как в системе. */
    val theme: Int = 0,
    val textScale: Float = 1f,
    val hiddenFolders: Set<String> = emptySet(),
    /** Песни короче этого не показываются. 0 — показывать все (кроме совсем коротких, до 10 с). */
    val minDurationSec: Int = 0,
    val pauseOnUnplug: Boolean = true,
    val fadeInMs: Int = 0,
    /** Плавный переход между песнями: конец затихает, начало нарастает. 0 — выкл. */
    val crossfadeSec: Int = 0,
    val speed: Float = 1f,
    val skipSilence: Boolean = false,
    /** 0 — название, 1 — исполнитель, 2 — недавно добавленные, 3 — длительность. */
    val songSort: Int = 0,
    /** 0 — по названию, 1 — по числу песен. */
    val groupSort: Int = 0,
    /** Караоке: слова песни на экране плеера. */
    val lyrics: Boolean = false,
    /** Подсказку «разрешите доступ к флешке» убрали крестиком. */
    val usbHintHidden: Boolean = false,
)

object Prefs {
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state

    @Synchronized
    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs = p
        val d = AppSettings()
        _state.value = AppSettings(
            theme = p.getInt("theme", d.theme),
            textScale = p.getFloat("textScale", d.textScale),
            hiddenFolders = p.getStringSet("hiddenFolders", emptySet())!!.toSet(),
            minDurationSec = p.getInt("minDuration", d.minDurationSec),
            pauseOnUnplug = p.getBoolean("pauseOnUnplug", d.pauseOnUnplug),
            fadeInMs = p.getInt("fadeIn", d.fadeInMs),
            crossfadeSec = p.getInt("crossfade", d.crossfadeSec),
            speed = p.getFloat("speed", d.speed),
            skipSilence = p.getBoolean("skipSilence", d.skipSilence),
            songSort = p.getInt("songSort", d.songSort),
            groupSort = p.getInt("groupSort", d.groupSort),
            lyrics = p.getBoolean("lyrics", d.lyrics),
            usbHintHidden = p.getBoolean("usbHintHidden", d.usbHintHidden),
        )
    }

    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(_state.value)
        _state.value = s
        prefs?.edit()
            ?.putInt("theme", s.theme)
            ?.putFloat("textScale", s.textScale)
            ?.putStringSet("hiddenFolders", s.hiddenFolders)
            ?.putInt("minDuration", s.minDurationSec)
            ?.putBoolean("pauseOnUnplug", s.pauseOnUnplug)
            ?.putInt("fadeIn", s.fadeInMs)
            ?.putInt("crossfade", s.crossfadeSec)
            ?.putFloat("speed", s.speed)
            ?.putBoolean("skipSilence", s.skipSilence)
            ?.putInt("songSort", s.songSort)
            ?.putInt("groupSort", s.groupSort)
            ?.putBoolean("lyrics", s.lyrics)
            ?.putBoolean("usbHintHidden", s.usbHintHidden)
            ?.apply()
    }
}
