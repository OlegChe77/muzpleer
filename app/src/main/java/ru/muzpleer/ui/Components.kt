package ru.muzpleer.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muzpleer.data.Track
import kotlinx.coroutines.launch
import ru.muzpleer.data.rememberArtwork
import kotlin.math.cos
import kotlin.math.sin

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    val w = when {
        m10 == 1 && m100 != 11 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
    return "$n $w"
}

fun songs(n: Int) = plural(n, "песня", "песни", "песен")

/** Угол бобин: крутится, пока играет, и плавно останавливается на месте. */
@Composable
fun rememberReelAngle(playing: Boolean, speed: Float = 140f): State<Float> {
    val ctx = LocalContext.current
    val animOff = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, animOff) {
        if (!playing || animOff) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { t ->
                angle.floatValue = (angle.floatValue + (t - last) / 1e9f * speed) % 360f
                last = t
            }
        }
    }
    return angle
}

/** Бобина: бумажная втулка с тремя зубцами. */
fun DrawScope.drawHub(center: Offset, r: Float, angle: Float, face: Color = Tape.Cream, hole: Color = Tape.Shell) {
    drawCircle(face, r, center)
    drawCircle(hole, r * 0.58f, center)
    rotate(angle, center) {
        for (k in 0 until 3) {
            val a = Math.toRadians((k * 120).toDouble())
            val inner = r * 0.3f
            val outer = r * 0.62f
            drawLine(
                face,
                Offset(center.x + (inner * cos(a)).toFloat(), center.y + (inner * sin(a)).toFloat()),
                Offset(center.x + (outer * cos(a)).toFloat(), center.y + (outer * sin(a)).toFloat()),
                strokeWidth = r * 0.28f,
            )
        }
    }
}

/** Клавиша магнитофонной деки: нажимается вниз, может оставаться «утопленной». */
@Composable
fun DeckKey(
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    latched: Boolean = false,
    height: Dp = 62.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val down = latched || pressed
    val shift by animateDpAsState(if (down) 4.dp else 0.dp, label = "key")
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(8.dp, 8.dp, 10.dp, 10.dp)
    Box(
        modifier
            .height(height)
            .semantics { contentDescription = description }
            .clickable(interaction, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
    ) {
        Box(
            Modifier
                .offset(y = shift)
                .fillMaxWidth()
                .height(height - shift)
                .clip(shape)
                .background(if (latched) Color.Black else Tape.KeyShadow),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = if (down) 3.dp else 7.dp)
                    .clip(shape)
                    .background(if (latched) Tape.Ink else Tape.Paper),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides if (latched) Tape.Paper else Tape.Ink,
                ) { content() }
            }
        }
    }
}

/** Небольшая бумажная кнопка с иконкой и подписью. */
@Composable
fun PaperChip(
    icon: ImageVector,
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    description: String = text ?: "",
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Tape.Ink else Tape.Paper.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (active) Tape.Paper else Tape.Ink
        Icon(icon, null, tint = c, modifier = Modifier.size(20.dp))
        if (text != null) {
            Spacer(Modifier.width(6.dp))
            Text(text, color = c, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Обложка или нарисованная мини-кассета, если обложки нет. */
@Composable
fun Cover(track: Track?, size: Dp, modifier: Modifier = Modifier) {
    val art = rememberArtwork(track)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 7)).background(Tape.Shell),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val u = this.size.width
                drawRect(Tape.Cream, Offset(u * 0.14f, u * 0.2f), androidx.compose.ui.geometry.Size(u * 0.72f, u * 0.34f))
                drawRect(Tape.Red, Offset(u * 0.14f, u * 0.33f), androidx.compose.ui.geometry.Size(u * 0.72f, u * 0.06f))
                drawHub(Offset(u * 0.33f, u * 0.68f), u * 0.12f, 0f)
                drawHub(Offset(u * 0.67f, u * 0.68f), u * 0.12f, 0f)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    current: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onEnqueue: () -> Unit,
    onArtist: (() -> Unit)?,
    onAlbum: (() -> Unit)?,
    favorite: Boolean,
    onFavorite: () -> Unit,
    showNumber: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(start = 20.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showNumber) {
            Text(
                if (track.trackNo > 0) track.trackNo.toString() else "·",
                Modifier.width(32.dp), color = Tape.Brown, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            )
        } else {
            Cover(track, 52.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 18.5.sp,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                color = if (current) Tape.Red else Tape.Ink,
            )
            Text(
                track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp, color = Tape.Brown,
            )
        }
        if (track.durationMs > 0) Text(formatTime(track.durationMs), fontSize = 13.sp, color = Tape.Brown, modifier = Modifier.padding(start = 8.dp))
        Box {
            androidx.compose.material3.IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, "Действия", tint = Tape.Brown)
            }
            DropdownMenu(menu, { menu = false }, containerColor = Tape.Paper) {
                DropdownMenuItem({ Text("Играть следующей") }, { menu = false; onPlayNext() })
                DropdownMenuItem({ Text("Добавить в очередь") }, { menu = false; onEnqueue() })
                DropdownMenuItem({ Text(if (favorite) "Убрать из любимых" else "В любимые") }, { menu = false; onFavorite() })
                if (onArtist != null) DropdownMenuItem({ Text("Исполнитель: ${track.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis) }, { menu = false; onArtist() })
                if (onAlbum != null) DropdownMenuItem({ Text("Альбом: ${track.album}", maxLines = 1, overflow = TextOverflow.Ellipsis) }, { menu = false; onAlbum() })
            }
        }
    }
}

/** Мини-плеер внизу библиотеки: тёмная полоска кассеты с бобинами. Смахнуть влево — следующая, вправо — предыдущая, вверх — открыть. */
@Composable
fun MiniPlayer(
    track: Track,
    playing: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val angle by rememberReelAngle(playing)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = shift.value
                alpha = 1f - (kotlin.math.abs(shift.value) / size.width).coerceIn(0f, 0.6f)
            }
            .pointerInput(Unit) {
                val limit = 80.dp.toPx()
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDragEnd = {
                        scope.launch {
                            when {
                                dy < -limit * 0.6f && -dy > kotlin.math.abs(dx) -> { onOpen(); shift.animateTo(0f) }
                                kotlin.math.abs(dx) > limit -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (dx < 0) onNext() else onPrev()
                                    shift.animateTo(if (dx < 0) -size.width.toFloat() else size.width.toFloat())
                                    shift.snapTo(0f)
                                }
                                else -> shift.animateTo(0f)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { shift.animateTo(0f) } },
                ) { change, drag ->
                    change.consume()
                    dx += drag.x
                    dy += drag.y
                    scope.launch { shift.snapTo(dx) }
                }
            }
            .clip(RoundedCornerShape(18.dp))
            .background(Tape.Shell)
            .clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(52.dp, 30.dp)) {
                val h = size.height
                drawRoundRect(Tape.Window, cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
                drawHub(Offset(h * 0.5f, h / 2), h * 0.36f, angle)
                drawHub(Offset(size.width - h * 0.5f, h / 2), h * 0.36f, angle)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Tape.Cream, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Tape.Cream.copy(alpha = 0.65f), fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.material3.IconButton(onClick = onToggle) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Пауза" else "Играть", tint = Tape.Cream, modifier = Modifier.size(32.dp))
            }
            androidx.compose.material3.IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, "Следующая", tint = Tape.Cream, modifier = Modifier.size(30.dp))
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 14.dp, vertical = 5.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Tape.Cream.copy(alpha = 0.15f)),
        ) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(Tape.Orange))
        }
    }
}
