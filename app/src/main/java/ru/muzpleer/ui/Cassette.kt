package ru.muzpleer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.muzpleer.data.Track
import ru.muzpleer.data.rememberArtwork

private const val W = 296f
private const val H = 190f

/**
 * Кассета. Подпись от руки: «Исполнитель — Песня». Бобины крутятся, пока играет;
 * плёнка перематывается с левой бобины на правую по ходу песни.
 */
@Composable
fun Cassette(
    track: Track?,
    progress: Float,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val angle by rememberReelAngle(playing)
    val art = rememberArtwork(track)
    BoxWithConstraints(
        modifier
            .aspectRatio(W / H)
            .semantics { contentDescription = if (playing) "Кассета, нажмите для паузы" else "Кассета, нажмите для воспроизведения" }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        val u = maxWidth / W
        val density = LocalDensity.current
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / W
            fun o(x: Float, y: Float) = Offset(x * k, y * k)
            fun s(w: Float, h: Float) = Size(w * k, h * k)

            // тень и корпус
            drawRoundRect(Color.Black.copy(alpha = 0.18f), o(0f, 7f), s(W, H - 7f), CornerRadius(14 * k))
            drawRoundRect(Tape.Shell, o(0f, 0f), s(W, H - 7f), CornerRadius(14 * k))
            // винты
            for ((x, y) in listOf(12f to 12f, W - 12f to 12f, 12f to H - 19f, W - 12f to H - 19f)) {
                drawCircle(Tape.Screw, 4.6f * k, o(x, y))
                drawLine(Tape.Shell, o(x - 3f, y), o(x + 3f, y), 1.4f * k)
            }
            // бумажная наклейка
            drawRoundRect(Tape.Cream, o(16f, 12f), s(W - 32f, 122f), CornerRadius(6 * k))
            drawLine(Tape.CreamLine, o(26f, 44f), o(W - 26f, 44f), 1f * k)
            drawRect(Tape.Red, o(16f, 50f), s(W - 32f, 6f))
            drawRect(Tape.Orange, o(16f, 56f), s(W - 32f, 6f))

            // окошко с плёнкой
            val win = RoundRect(58f * k, 72f * k, 238f * k, 122f * k, CornerRadius(25f * k))
            val winPath = Path().apply { addRoundRect(win) }
            val p = progress.coerceIn(0f, 1f)
            val rMin = 17f
            val rMax = 44f
            val left = o(90f, 97f)
            val right = o(206f, 97f)
            clipPath(winPath) {
                drawRect(Tape.Window, o(58f, 72f), s(180f, 50f))
                val rl = (rMax - (rMax - rMin) * p) * k
                val rr = (rMin + (rMax - rMin) * p) * k
                drawCircle(Tape.TapeBrown, rl, left)
                drawCircle(Tape.TapeBrown, rr, right)
                var r = rMin * k + 4 * k
                while (r < rMax * k) {
                    if (r < rl) drawCircle(Tape.TapeDark, r, left, style = Stroke(0.8f * k))
                    if (r < rr) drawCircle(Tape.TapeDark, r, right, style = Stroke(0.8f * k))
                    r += 5 * k
                }
                // блик на стекле
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0f)),
                        start = o(110f, 72f), end = o(150f, 122f),
                    ),
                    o(58f, 72f), s(180f, 50f),
                )
            }
            drawHub(left, 14f * k, angle)
            drawHub(right, 14f * k, angle)

            // нижняя площадка
            val foot = Path().apply {
                moveTo(66f * k, (H - 7f) * k)
                lineTo(78f * k, 150f * k)
                lineTo(218f * k, 150f * k)
                lineTo(230f * k, (H - 7f) * k)
                close()
            }
            drawPath(foot, Tape.ShellLight)
            drawCircle(Tape.Shell, 4f * k, o(104f, 168f))
            drawCircle(Tape.Shell, 4f * k, o(192f, 168f))
            drawRect(Tape.Shell, o(140f, 162f), s(16f, 10f))
        }

        // подписи поверх рисунка
        val label = track?.let { "${it.artist} — ${it.title}" } ?: "Чистая кассета"
        val maxTextW = if (art != null) 196f else 240f
        val fs = with(density) {
            val base = 24f
            val fit = maxTextW / (label.length * 0.44f).coerceAtLeast(1f)
            (u * base.coerceAtMost(fit).coerceAtLeast(15f)).toSp()
        }
        Text(
            label,
            Modifier.offset(u * 26f, u * 13f).width(u * maxTextW),
            fontFamily = Hand, fontWeight = FontWeight.SemiBold, fontSize = fs,
            color = Tape.CreamPen, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            "A",
            Modifier.offset(u * 27f, u * 70f),
            fontFamily = Rubik, fontWeight = FontWeight.ExtraBold,
            fontSize = with(density) { (u * 30f).toSp() }, color = Tape.CreamInk,
        )
        if (track != null && track.durationMs > 0) {
            Text(
                formatTime(track.durationMs),
                Modifier.offset(u * 240f, u * 84f),
                fontFamily = Hand, fontWeight = FontWeight.Bold,
                fontSize = with(density) { (u * 19f).toSp() }, color = Tape.CreamPen,
            )
        }
        if (art != null) {
            Image(
                art, null,
                Modifier
                    .offset(u * 238f, u * 8f)
                    .size(u * 40f)
                    .rotate(4f)
                    .clip(RoundedCornerShape(u * 3f)),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
