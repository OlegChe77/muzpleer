package ru.muzpleer.playback.fx

/** Настройки звука: эквалайзер, басы, караоке. Чистые данные — их читают экран и звуковой поток. */
data class FxSettings(
    val enabled: Boolean = false,
    /** Ключ стиля из [EqPresets] или [EqPresets.CUSTOM]. */
    val preset: String = EqPresets.FLAT,
    /** Полосы своего стиля, дБ. */
    val custom: List<Float> = EqPresets.flat(),
    /** Усиление басов (колокол вокруг [BASS_HZ]), 0..[MAX_BASS_DB] дБ. */
    val bassDb: Float = 0f,
    val karaoke: Boolean = false,
    /** Сила подавления голоса, 0..1. */
    val karaokeStrength: Float = 0.85f,
) {
    /** Полосы, которые сейчас звучат. */
    val gains: List<Float> get() = EqPresets.byKey[preset]?.gains ?: custom

    companion object {
        val BANDS_HZ = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        const val MAX_DB = 12f
        const val MAX_BASS_DB = 12f
        /**
         * Басы — широкий колокол 90 Гц (Q 0.7): при +12 — 60 Гц +8.6, 90 Гц +12, 150 Гц +7.5, 200 Гц +5, 30 Гц лишь +3.
         * Полка 100 Гц прежде поднимала в основном инфрабас (его не слышно, а запас он съедал), а 150–200 Гц,
         * которые слышны в наушниках и динамике телефона, — всего на 1.5–3 дБ.
         */
        const val BASS_HZ = 90.0
        const val BASS_Q = 0.7
        /**
         * Добротность полос. Шире октавной (1.41): соседние подъёмы сливаются без горбов между полосами,
         * а взаимное влияние полос убирает [FxEngine.internalGains].
         */
        const val BAND_Q = 1.0
        /** Верхняя полоса («16 кГц») — полка от 11 кГц: колокол у самой границы частот сжимается и даёт провал на 12 кГц. */
        const val TOP_SHELF_HZ = 11000.0
    }
}

data class EqPreset(val key: String, val title: String, val gains: List<Float>)

object EqPresets {
    const val FLAT = "flat"
    const val CUSTOM = "custom"

    fun flat() = List(FxSettings.BANDS_HZ.size) { 0f }

    private fun p(key: String, title: String, vararg g: Int) = EqPreset(key, title, g.map { it.toFloat() })

    /**
     * Готовые стили; полосы 31 Гц … 16 кГц. Значения — настоящие дБ на частоте полосы
     * (полосы не складываются сверх подписи), поэтому они крупнее прежних, где наложение добавляло 20–40 %.
     */
    val all = listOf(
        p(FLAT, "Ровный", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        p("voice", "Громче голос", -4, -3, -2, 0, 2, 4, 6, 5, 2, 0),
        p("bass", "Больше низких", 6, 8, 7, 4, 1, 0, 0, 0, 0, 0),
        p("treble", "Больше высоких", 0, 0, 0, 0, 0, 1, 3, 5, 7, 8),
        p("rock", "Рок", 6, 5, 3, 1, -2, -2, 1, 4, 5, 6),
        p("pop", "Поп", -2, 0, 3, 5, 6, 4, 2, 0, -1, -2),
        p("classic", "Классика", 4, 3, 2, 0, -1, -1, 0, 2, 3, 4),
        p("jazz", "Джаз", 4, 3, 1, 2, -2, -2, 0, 2, 3, 4),
        p("electro", "Электроника", 6, 6, 2, 0, -2, 1, 0, 2, 5, 6),
        p("night", "Мягкий/ночной", -4, -3, -1, 0, 0, 0, -2, -4, -6, -7),
    )

    val byKey = all.associateBy { it.key }
}
