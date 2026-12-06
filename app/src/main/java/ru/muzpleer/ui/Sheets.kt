@file:OptIn(ExperimentalMaterial3Api::class)

package ru.muzpleer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muzpleer.PlayerViewModel
import ru.muzpleer.data.Prefs
import ru.muzpleer.playback.SleepTimer

@Composable
internal fun TapeSheet(onDismiss: () -> Unit, title: String, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tape.Paper,
        contentColor = Tape.Ink,
    ) {
        Text(
            title, Modifier.padding(horizontal = 24.dp),
            fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 34.sp, color = Tape.Pen,
        )
        Spacer(Modifier.height(8.dp))
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun QueueSheet(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val queue by vm.queue.collectAsState()
    val now by vm.now.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        val i = queue.indexOfFirst { it.index == now.index }
        if (i > 1) list.scrollToItem(i - 1)
    }
    TapeSheet(onDismiss, "Очередь · ${songs(queue.size)}") {
        LazyColumn(state = list) {
            itemsIndexed(queue, key = { _, e -> e.index }) { pos, e ->
                val current = e.index == now.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.jumpTo(e.index) }
                        .background(if (current) Tape.PaperLine.copy(alpha = 0.6f) else Tape.Paper)
                        .padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${pos + 1}.", Modifier.width(40.dp),
                        fontFamily = Hand, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = if (current) Tape.Red else Tape.Pen,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            e.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, fontSize = 17.sp,
                            color = if (current) Tape.Red else Tape.Ink,
                        )
                        Text(e.track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.5.sp, color = Tape.Brown)
                    }
                    if (!current) {
                        IconButton(onClick = { vm.removeAt(e.index) }) {
                            Icon(Icons.Rounded.Close, "Убрать из очереди", tint = Tape.Brown)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpeedSheet(onDismiss: () -> Unit) {
    val s by Prefs.state.collectAsState()
    TapeSheet(onDismiss, "Скорость") {
        Choice("Скорость воспроизведения", "Высота голоса сохраняется.", SPEEDS.map(::speedLabel), SPEEDS.indexOf(s.speed)) { i ->
            Prefs.update { it.copy(speed = SPEEDS[i]) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerSheet(onDismiss: () -> Unit) {
    val state by SleepTimer.state.collectAsState()
    TapeSheet(onDismiss, "Таймер сна") {
        Text(
            "Музыка встанет на паузу сама.",
            Modifier.padding(horizontal = 24.dp), color = Tape.Brown, fontSize = 14.sp,
        )
        Spacer(Modifier.height(14.dp))
        FlowRow(
            Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (m in listOf(10, 15, 20, 30, 45, 60, 90)) {
                DeckKey({ SleepTimer.start(m); onDismiss() }, "$m минут", Modifier.width(72.dp), height = 52.dp) {
                    Text("$m мин", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
            DeckKey(
                { SleepTimer.endOfTrack(); onDismiss() }, "В конце песни", Modifier.width(152.dp), height = 52.dp,
                latched = state == SleepTimer.State.EndOfTrack,
            ) { Text("В конце песни", fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            if (state != SleepTimer.State.Off) {
                DeckKey({ SleepTimer.cancel(); onDismiss() }, "Выключить таймер", Modifier.width(152.dp), height = 52.dp) {
                    Text("Выключить", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Tape.Red)
                }
            }
        }
    }
}
