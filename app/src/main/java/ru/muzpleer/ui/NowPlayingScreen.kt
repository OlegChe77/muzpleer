package ru.muzpleer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import ru.muzpleer.Detail
import ru.muzpleer.PlayerViewModel
import ru.muzpleer.data.NO_ARTIST
import ru.muzpleer.data.Prefs
import ru.muzpleer.lyrics.LyricsState
import ru.muzpleer.playback.AudioFx
import ru.muzpleer.playback.SleepTimer

private enum class Sheet { None, Queue, Timer, Eq, Speed }

@Composable
fun NowPlayingScreen(vm: PlayerViewModel) {
    val now by vm.now.collectAsState()
    val favs by vm.favorites.collectAsState()
    val timer by SleepTimer.state.collectAsState()
    val settings by Prefs.state.collectAsState()
    val fx by AudioFx.state.collectAsState()
    val channels by AudioFx.channels.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val track = now.track
    var sheet by remember { mutableStateOf(Sheet.None) }

    // Пока тянем полосу, показываем позицию пальца.
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val dur = now.duration.takeIf { it > 0 } ?: track?.durationMs ?: 0L
    val pos = if (dragging) (dragPos * dur).toLong() else now.position
    val progress = if (dur > 0) pos.toFloat() / dur else 0f

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Tape.Mustard)
            .pointerInput(Unit) { detectTapGestures { } } // не пропускать нажатия в библиотеку
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Кассета уступает место кнопкам, чтобы всё помещалось без прокрутки.
        val cassetteMax = ((maxHeight - 522.dp) * (296f / 190f)).coerceIn(170.dp, 440.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.showPlayer.value = false }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", tint = Tape.Ink, modifier = Modifier.size(30.dp))
                }
                Text(
                    if (now.count > 0) "${if (now.radio) "Станция" else "Трек"} ${now.index + 1} из ${now.count}" else "",
                    Modifier.weight(1f), color = Tape.Brown, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = { vm.showSettings.value = true }) {
                    Icon(Icons.Rounded.Settings, "Настройки", tint = Tape.Ink)
                }
            }

            var swipe by remember { mutableFloatStateOf(0f) }
            if (settings.lyrics && !now.radio) LyricsCard(
                lyrics, now.position, voiceOff = fx.karaoke, stereo = channels == 2,
                onVoice = { AudioFx.setKaraoke(!fx.karaoke) }, onSeek = vm::seekTo, onRetry = vm::retryLyrics,
                modifier = Modifier
                    .padding(horizontal = 22.dp, vertical = 6.dp)
                    .widthIn(max = cassetteMax)
                    .fillMaxWidth()
                    .aspectRatio(296f / 220f),
            ) else Cassette(
                track, progress, now.playing, onClick = vm::toggle,
                modifier = Modifier
                    .padding(horizontal = 22.dp, vertical = 6.dp)
                    .widthIn(max = cassetteMax)
                    .fillMaxWidth()
                    .graphicsLayer { translationX = swipe * 0.5f }
                    .pointerInput(Unit) {
                        val limit = 70.dp.toPx()
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (swipe < -limit) vm.next() else if (swipe > limit) vm.prev()
                                swipe = 0f
                            },
                            onDragCancel = { swipe = 0f },
                        ) { _, dx -> swipe += dx }
                    },
            )

            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track?.title ?: "Ничего не играет",
                            fontSize = 31.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, color = Tape.Ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        val artist = track?.artist
                        Text(
                            artist ?: "",
                            Modifier
                                .padding(top = 3.dp)
                                .clickable(enabled = artist != null && artist != NO_ARTIST && !now.radio) {
                                    vm.detail.value = Detail.Artist(artist!!)
                                    vm.showPlayer.value = false
                                },
                            fontSize = 18.sp, fontWeight = FontWeight.Medium, color = Tape.Brown,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Counter(pos)
                }

                Spacer(Modifier.height(12.dp))
                // У прямого эфира нет ни конца, ни перемотки.
                if (!now.radio) SeekBar(
                    progress,
                    onDrag = { f -> dragging = true; dragPos = f },
                    onRelease = { f -> dragging = false; vm.seekTo((f * dur).toLong()) },
                )
                if (!now.radio) Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(pos), fontSize = 13.sp, color = Tape.Brown)
                    Text(formatTime(dur), fontSize = 13.sp, color = Tape.Brown)
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val m = Modifier.weight(1f)
                    DeckKey(vm::prev, "Предыдущая", m) { Icon(Icons.Rounded.SkipPrevious, null) }
                    DeckKey(vm::play, "Играть", m, latched = now.playing) { Icon(Icons.Rounded.PlayArrow, null) }
                    DeckKey(vm::pause, "Пауза", m, latched = !now.playing && track != null) { Icon(Icons.Rounded.Pause, null) }
                    DeckKey(vm::next, "Следующая", m) { Icon(Icons.Rounded.SkipNext, null) }
                    DeckKey(vm::toggleShuffle, if (now.shuffle) "Вперемешку: вкл" else "Вперемешку: выкл", m, latched = now.shuffle) {
                        Icon(Icons.Rounded.Shuffle, null)
                    }
                }

                // Все функции сразу на виду: два ряда по три.
                Spacer(Modifier.height(14.dp))
                val fav = track != null && track.id in favs
                val repeatText = when (now.repeat) {
                    Player.REPEAT_MODE_ONE -> "Повтор одной"
                    Player.REPEAT_MODE_ALL -> "Повтор всех"
                    else -> "Без повтора"
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val m = Modifier.weight(1f)
                        FeatureTile(Icons.AutoMirrored.Rounded.QueueMusic, "Очередь", m) { sheet = Sheet.Queue }
                        FeatureTile(Icons.Rounded.Equalizer, "Эквалайзер", m) { sheet = Sheet.Eq }
                        FeatureTile(Icons.Rounded.Bedtime, if (timer == SleepTimer.State.Off) "Таймер сна" else timerLabel(timer), m, active = timer != SleepTimer.State.Off) { sheet = Sheet.Timer }
                    }
                    if (!now.radio) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val m = Modifier.weight(1f)
                        FeatureTile(
                            if (now.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            repeatText, m, active = now.repeat != Player.REPEAT_MODE_OFF, onClick = vm::cycleRepeat,
                        )
                        FeatureTile(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (fav) "В любимых" else "В любимые", m, active = fav,
                        ) { track?.let(vm::toggleFavorite) }
                        FeatureTile(Icons.Rounded.Speed, "Скорость ${speedLabel(settings.speed)}", m, active = settings.speed != 1f) { sheet = Sheet.Speed }
                    }
                    if (!now.radio) KaraokeKey(settings.lyrics, lyrics, onClick = { vm.setLyrics(!settings.lyrics) }, onLongClick = { sheet = Sheet.Eq })
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    when (sheet) {
        Sheet.Queue -> QueueSheet(vm) { sheet = Sheet.None }
        Sheet.Timer -> TimerSheet { sheet = Sheet.None }
        Sheet.Eq -> EqSheet { sheet = Sheet.None }
        Sheet.Speed -> SpeedSheet { sheet = Sheet.None }
        Sheet.None -> {}
    }
}

/** Полоса во всю ширину: караоке — слова песни вместо кассеты; долгое нажатие — эквалайзер («Убрать голос»). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun KaraokeKey(on: Boolean, state: LyricsState, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = if (on) Tape.Paper else Tape.Ink
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (on) Tape.Ink else Tape.Paper.copy(alpha = 0.7f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = if (on) "Караоке: включено" else "Караоке: выключено" }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Mic, null, tint = c, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text("Караоке", Modifier.weight(1f), color = c, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            when {
                !on -> "слова на экране"
                state is LyricsState.Ready -> if (state.lyrics.synced) "слова в такт" else "слова без такта"
                state is LyricsState.None -> if (state.search == ru.muzpleer.lyrics.Search.Now) "ищу слова…" else "слов пока нет"
                else -> "ищу слова…"
            },
            color = if (on) Tape.Paper.copy(alpha = 0.8f) else Tape.Brown, fontSize = 13.sp,
        )
    }
}

/** Крупная плитка функции: значок и подпись. */
@Composable
private fun FeatureTile(icon: ImageVector, label: String, modifier: Modifier, active: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Tape.Ink else Tape.Paper.copy(alpha = 0.7f))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val c = if (active) Tape.Paper else Tape.Ink
        Icon(icon, null, tint = c, modifier = Modifier.size(25.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = c, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun timerLabel(state: SleepTimer.State): String {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (state is SleepTimer.State.At) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    return when (state) {
        SleepTimer.State.Off -> "Таймер"
        SleepTimer.State.EndOfTrack -> "После песни"
        is SleepTimer.State.At -> {
            val left = ((state.endsAt - nowMs) / 1000).coerceAtLeast(0)
            if (left >= 60) "${(left + 59) / 60} мин" else "$left с"
        }
    }
}

/** Счётчик ленты, как на магнитофоне: минуты и секунды в четырёх окошках. */
@Composable
private fun Counter(ms: Long) {
    val s = (ms / 1000).coerceAtLeast(0)
    val digits = "%02d%02d".format((s / 60) % 100, s % 60)
    Row(
        Modifier.semantics { contentDescription = "Прошло ${formatTime(ms)}" }.padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        digits.forEach { d ->
            Box(
                Modifier.size(21.dp, 29.dp).clip(RoundedCornerShape(4.dp)).background(Tape.Shell),
                contentAlignment = Alignment.Center,
            ) {
                Text(d.toString(), color = Tape.Cream, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SeekBar(progress: Float, onDrag: (Float) -> Unit, onRelease: (Float) -> Unit) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics { contentDescription = "Позиция в песне" }
            .pointerInput(Unit) {
                detectTapGestures { o -> onRelease((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                var f = 0f
                detectHorizontalDragGestures(
                    onDragStart = { o -> f = (o.x / size.width).coerceIn(0f, 1f); onDrag(f) },
                    onDragEnd = { onRelease(f) },
                    onDragCancel = { onRelease(f) },
                ) { change, _ ->
                    f = (change.position.x / size.width).coerceIn(0f, 1f)
                    onDrag(f)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Tape.Ink.copy(alpha = 0.18f)))
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Tape.Ink))
        Box(
            Modifier
                .padding(start = (maxWidth - 18.dp) * progress.coerceIn(0f, 1f))
                .size(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Tape.Ink),
        )
    }
}
