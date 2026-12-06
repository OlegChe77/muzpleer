package ru.muzpleer.playback

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ru.muzpleer.playback.fx.EqPresets
import ru.muzpleer.playback.fx.FxSettings

/**
 * Свой эквалайзер, басы и караоке. Звук обрабатывает сам плеер ([ru.muzpleer.playback.fx.FxProcessor]),
 * поэтому работает одинаково на любом телефоне. Здесь — только настройки и их сохранение.
 */
object AudioFx {
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(FxSettings())
    val state: StateFlow<FxSettings> = _state

    /** Каналов в играющей песне (караоке работает только в стерео). */
    private val _channels = MutableStateFlow(2)
    val channels: StateFlow<Int> = _channels

    @Synchronized
    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("fx2", Context.MODE_PRIVATE)
        prefs = p
        val d = FxSettings()
        val custom = p.getString("custom", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == FxSettings.BANDS_HZ.size } ?: d.custom
        val preset = p.getString("preset", d.preset)!!.takeIf { it == EqPresets.CUSTOM || it in EqPresets.byKey } ?: d.preset
        _state.value = FxSettings(
            enabled = p.getBoolean("on", d.enabled),
            preset = preset,
            custom = custom,
            bassDb = p.getFloat("bass", d.bassDb),
            karaoke = p.getBoolean("karaoke", d.karaoke),
            karaokeStrength = p.getFloat("karaokeStrength", d.karaokeStrength),
        )
    }

    fun update(change: (FxSettings) -> FxSettings) {
        val s = change(_state.value)
        _state.value = s
        prefs?.edit()
            ?.putBoolean("on", s.enabled)
            ?.putString("preset", s.preset)
            ?.putString("custom", s.custom.joinToString(","))
            ?.putFloat("bass", s.bassDb)
            ?.putBoolean("karaoke", s.karaoke)
            ?.putFloat("karaokeStrength", s.karaokeStrength)
            ?.apply()
    }

    fun setEnabled(on: Boolean) = update { it.copy(enabled = on) }

    /** Движение ползунка превращает текущий стиль в «Свой». */
    fun setBand(index: Int, db: Float) = update { s ->
        val g = s.gains.toMutableList()
        g[index] = db.coerceIn(-FxSettings.MAX_DB, FxSettings.MAX_DB)
        s.copy(enabled = true, preset = EqPresets.CUSTOM, custom = g)
    }

    fun usePreset(key: String) = update { it.copy(enabled = true, preset = key) }

    fun setBass(db: Float) = update { it.copy(enabled = true, bassDb = db.coerceIn(0f, FxSettings.MAX_BASS_DB)) }

    fun setKaraoke(on: Boolean) = update { it.copy(karaoke = on) }

    fun setKaraokeStrength(v: Float) = update { it.copy(karaoke = true, karaokeStrength = v.coerceIn(0f, 1f)) }

    internal fun onChannels(n: Int) { _channels.value = n }
}
