@file:OptIn(ExperimentalTextApi::class)

package ru.muzpleer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import ru.muzpleer.R

/** Палитра «Кассеты». Цвета фона и бумаги зависят от темы; корпус и наклейка кассеты — нет. */
object Tape {
    var dark by mutableStateOf(false)
    private fun pick(light: Long, night: Long) = Color(if (dark) night else light)

    val Mustard get() = pick(0xFFE8B84A, 0xFF1F1C19)
    val MustardDark get() = pick(0xFFD9A93C, 0xFF2A2622)
    val Ink get() = pick(0xFF2A2118, 0xFFF1E6CC)
    val Brown get() = pick(0xFF5B4520, 0xFFC4AE84)
    val Paper get() = pick(0xFFF4ECD9, 0xFF35302A)
    val PaperLine get() = pick(0xFFD8CDB4, 0xFF4A433A)
    val KeyShadow get() = pick(0xFFB99A55, 0xFF0F0D0B)
    val Pen get() = pick(0xFF1F3A8A, 0xFF9DB4F2)
    val Red get() = pick(0xFFE0562B, 0xFFF0784F)

    val Cream = Color(0xFFF4ECD9)
    val CreamLine = Color(0xFFD8CDB4)
    val CreamInk = Color(0xFF2A2118)
    val CreamPen = Color(0xFF1F3A8A)
    val Shell = Color(0xFF2C2B2F)
    val ShellLight = Color(0xFF3A393E)
    val Window = Color(0xFF3A3036)
    val TapeBrown = Color(0xFF5A3A26)
    val TapeDark = Color(0xFF452C1C)
    val Orange = Color(0xFFF29A2E)
    val Screw = Color(0xFF77757C)
}

private fun w(weight: Int) = FontVariation.Settings(FontVariation.weight(weight))

val Rubik = FontFamily(
    Font(R.font.rubik, FontWeight.Normal, variationSettings = w(400)),
    Font(R.font.rubik, FontWeight.Medium, variationSettings = w(500)),
    Font(R.font.rubik, FontWeight.SemiBold, variationSettings = w(600)),
    Font(R.font.rubik, FontWeight.Bold, variationSettings = w(700)),
    Font(R.font.rubik, FontWeight.ExtraBold, variationSettings = w(800)),
)

/** Рукописный шрифт для подписей на кассете. */
val Hand = FontFamily(
    Font(R.font.caveat, FontWeight.Normal, variationSettings = w(500)),
    Font(R.font.caveat, FontWeight.SemiBold, variationSettings = w(600)),
    Font(R.font.caveat, FontWeight.Bold, variationSettings = w(700)),
)

@Composable
fun MuzTheme(textScale: Float = 1f, content: @Composable () -> Unit) {
    val b = Typography()
    fun TextStyle.r() = copy(fontFamily = Rubik)
    val typo = Typography(
        displayLarge = b.displayLarge.r(), displayMedium = b.displayMedium.r(), displaySmall = b.displaySmall.r(),
        headlineLarge = b.headlineLarge.r(), headlineMedium = b.headlineMedium.r(), headlineSmall = b.headlineSmall.r(),
        titleLarge = b.titleLarge.r(), titleMedium = b.titleMedium.r(), titleSmall = b.titleSmall.r(),
        bodyLarge = b.bodyLarge.r(), bodyMedium = b.bodyMedium.r(), bodySmall = b.bodySmall.r(),
        labelLarge = b.labelLarge.r(), labelMedium = b.labelMedium.r(), labelSmall = b.labelSmall.r(),
    )
    val colors = lightColorScheme(
        primary = Tape.Ink, onPrimary = Tape.Paper,
        secondary = Tape.Red, onSecondary = Tape.Paper,
        background = Tape.Mustard, onBackground = Tape.Ink,
        surface = Tape.Paper, onSurface = Tape.Ink,
        surfaceVariant = Tape.PaperLine, onSurfaceVariant = Tape.Brown,
        surfaceContainer = Tape.Paper, surfaceContainerLow = Tape.Paper, surfaceContainerHigh = Tape.Paper,
        outline = Tape.KeyShadow,
    )
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * textScale)) {
        MaterialTheme(colorScheme = colors, typography = typo, content = content)
    }
}
