package ru.muzpleer.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import ru.muzpleer.lyrics.Lrc
import ru.muzpleer.lyrics.Lyrics
import ru.muzpleer.lyrics.LyricsRepo
import ru.muzpleer.lyrics.LyricsState
import ru.muzpleer.lyrics.Search

/**
 * Вкладыш кассеты со словами песни. Звучащая строка — синей ручкой и крупнее,
 * спетые бледнеют. Нажатие на строку — перемотка к ней.
 */
@Composable
fun LyricsCard(
    state: LyricsState,
    positionMs: Long,
    voiceOff: Boolean,
    stereo: Boolean,
    onVoice: () -> Unit,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Tape.Shell).padding(7.dp)) {
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Tape.Cream)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 3.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Слова", fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 23.sp, color = Tape.CreamPen)
                Spacer(Modifier.width(8.dp))
                SourceInfo(state, Modifier.weight(1f))
                Spacer(Modifier.width(4.dp))
                VoiceChip(voiceOff, stereo, onVoice)
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(Tape.Red))
            Box(Modifier.fillMaxWidth().height(3.dp).background(Tape.Orange))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (state) {
                    LyricsState.Off, LyricsState.Loading -> Note("Ищу слова…")
                    is LyricsState.None -> NotFound(state, onRetry)
                    is LyricsState.Ready ->
                        if (state.lyrics.synced) SyncedLines(state.lyrics, positionMs, onSeek)
                        else PlainLines(state.lyrics)
                }
            }
        }
    }
}

/** Откуда слова и идёт ли ещё поиск: «lrclib.net» / «ищу слова в такт…». */
@Composable
private fun SourceInfo(state: LyricsState, modifier: Modifier) {
    val ink = Tape.CreamInk.copy(alpha = 0.55f)
    val src = (state as? LyricsState.Ready)?.source?.label
    val search = when (state) {
        is LyricsState.Ready -> state.search
        is LyricsState.None -> state.search
        LyricsState.Loading -> Search.Now
        LyricsState.Off -> Search.Done
    }
    val plain = state is LyricsState.Ready && !state.lyrics.synced
    val status = when {
        search == Search.Now && state is LyricsState.Ready -> "ищу слова в такт…"
        search == Search.Now -> "ищу в интернете…"
        search == Search.Later && plain -> "без такта, поищу ещё"
        search == Search.Later -> "поищу ещё"
        plain -> "без такта"
        else -> null
    }
    Column(modifier) {
        if (src != null) Text(src, fontSize = 12.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (status != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (search == Search.Now) {
                    CircularProgressIndicator(Modifier.size(9.dp), color = Tape.CreamPen, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(status, fontSize = 11.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun VoiceChip(on: Boolean, stereo: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) Tape.CreamInk else Tape.CreamLine.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (on) "Голос убран, нажмите, чтобы вернуть" else "Убрать голос" }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (on) Tape.Cream else Tape.CreamInk
        Icon(if (on) Icons.Rounded.MicOff else Icons.Rounded.Mic, null, tint = c, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            when {
                !on -> "Убрать голос"
                stereo -> "Голос убран"
                else -> "Запись моно"
            },
            color = c, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        )
    }
}

@Composable
private fun Note(text: String) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Text(text, fontFamily = Hand, fontSize = 24.sp, color = Tape.CreamInk.copy(alpha = 0.7f), textAlign = TextAlign.Center)
    }
}

@Composable
private fun NotFound(state: LyricsState.None, onRetry: () -> Unit) {
    val ctx = LocalContext.current
    // Вернулись из настроек с доступом к файлам — ищем .lrc заново.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (state.noFileAccess && LyricsRepo.hasFileAccess()) onRetry()
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                state.search == Search.Now -> "Ищу слова…\nlrclib.net, music.163.com, genius.com"
                state.offline -> "Слов нет, а интернет молчит.\nПоищу, когда появится связь."
                state.search == Search.Later -> "Слов пока не нашлось.\nПоищу ещё, пока песня играет."
                else -> "Слов к этой песне не нашлось."
            },
            fontFamily = Hand, fontSize = 23.sp, lineHeight = 25.sp, color = Tape.CreamInk.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.search != Search.Now) PaperButton("Искать сейчас", onRetry)
            if (state.noFileAccess) {
                PaperButton("Читать .lrc") {
                    val pkg = Uri.parse("package:" + ctx.packageName)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg))
                        } catch (e: ActivityNotFoundException) {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        }
                    }
                }
            }
        }
        if (state.noFileAccess) {
            Text(
                "Чтобы брать слова из .lrc рядом с песней, нужен доступ ко всем файлам.",
                Modifier.padding(top = 6.dp), fontSize = 11.sp, color = Tape.CreamInk.copy(alpha = 0.55f), textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PaperButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Tape.CreamInk)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        color = Tape.Cream, fontSize = 13.sp, fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun SyncedLines(lyrics: Lyrics, positionMs: Long, onSeek: (Long) -> Unit) {
    val lines = lyrics.lines
    val cur = Lrc.currentIndex(lines, positionMs)
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // -1 — палец на списке; иначе когда отпустили.
    var releasedAt by remember(lyrics) { mutableLongStateOf(0L) }

    LaunchedEffect(lyrics) { list.scrollToItem(cur.coerceAtLeast(0)) }
    LaunchedEffect(cur, dragged) {
        if (dragged) { releasedAt = -1L; return@LaunchedEffect }
        if (releasedAt == -1L) releasedAt = System.currentTimeMillis()
        // Листали сами — дать дочитать, потом вернуться к звучащей строке.
        val wait = releasedAt + 3000 - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        list.animateScrollToItem(cur.coerceAtLeast(0))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(top = maxHeight * 0.36f, bottom = maxHeight * 0.6f),
        ) {
            itemsIndexed(lines) { i, line ->
                val now = i == cur
                val color by animateColorAsState(
                    when {
                        now -> Tape.CreamPen
                        i < cur -> Tape.CreamInk.copy(alpha = 0.38f)
                        else -> Tape.CreamInk.copy(alpha = 0.82f)
                    },
                    label = "lyricColor",
                )
                val scale by animateFloatAsState(if (now) 1.12f else 1f, label = "lyricScale")
                Text(
                    line.text.ifEmpty { "♪" },
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(line.timeMs) }
                        .padding(start = 14.dp, end = 30.dp, top = 3.dp, bottom = 3.dp)
                        .graphicsLayer {
                            scaleX = scale; scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                    fontFamily = Hand, fontSize = 25.sp, lineHeight = 27.sp,
                    fontWeight = if (now) FontWeight.Bold else FontWeight.SemiBold,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun PlainLines(lyrics: Lyrics) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 10.dp)) {
        itemsIndexed(lyrics.lines) { _, line ->
            Text(
                line.text,
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                fontFamily = Hand, fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold,
                color = Tape.CreamInk.copy(alpha = 0.85f), maxLines = 6, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
