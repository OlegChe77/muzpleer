package ru.muzpleer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muzpleer.PlayerViewModel
import ru.muzpleer.data.AppSettings
import ru.muzpleer.data.FolderScan
import ru.muzpleer.data.Prefs
import ru.muzpleer.playback.SleepTimer
import ru.muzpleer.update.Updater
import java.text.Collator
import java.util.Locale

private enum class SettingsSheet { None, Eq, Timer }

val SPEEDS = listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f)

fun speedLabel(v: Float) = "%.2f".format(v).trimEnd('0').trimEnd(',', '.') + "×"

@Composable
fun SettingsScreen(vm: PlayerViewModel) {
    val s by Prefs.state.collectAsState()
    val all by vm.allTracks.collectAsState()
    val timer by SleepTimer.state.collectAsState()
    var sheet by remember { mutableStateOf(SettingsSheet.None) }
    val ctx = LocalContext.current
    val version = remember {
        runCatching { "${ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName}, сборка ${Updater.current(ctx)}" }.getOrNull() ?: ""
    }
    val scan by FolderScan.state.collectAsState()
    val trees by vm.trees.collectAsState()
    val update by Updater.state.collectAsState()
    val pickFolder = rememberFolderPicker(vm)
    fun set(change: (AppSettings) -> AppSettings) = Prefs.update(change)

    Column(
        Modifier
            .fillMaxSize()
            .background(Tape.Mustard)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showSettings.value = false }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад", tint = Tape.Ink)
            }
            Text("Настройки", fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 40.sp, color = Tape.Ink)
        }

        Section("Звук")
        Card {
            LinkRow(Icons.Rounded.Equalizer, "Эквалайзер, басы, голос", null) { sheet = SettingsSheet.Eq }
            LinkRow(
                Icons.Rounded.Bedtime, "Таймер сна",
                if (timer == SleepTimer.State.Off) "выключен" else timerLabel(timer),
            ) { sheet = SettingsSheet.Timer }
            Choice("Скорость воспроизведения", null, SPEEDS.map(::speedLabel), SPEEDS.indexOf(s.speed)) { i ->
                set { it.copy(speed = SPEEDS[i]) }
            }
            Toggle("Пропускать тишину", "Вырезает паузы в начале, в конце и внутри записи.", s.skipSilence) { v ->
                set { it.copy(skipSilence = v) }
            }
            val fades = listOf(0, 1000, 3000)
            Choice("Плавное нарастание громкости", "При нажатии «Играть».", listOf("Выкл", "1 с", "3 с"), fades.indexOf(s.fadeInMs)) { i ->
                set { it.copy(fadeInMs = fades[i]) }
            }
            val cross = listOf(0, 3, 5, 8, 12)
            Choice(
                "Плавный переход между песнями", "Конец песни затихает, следующая плавно нарастает.",
                cross.map { if (it == 0) "Выкл" else "$it с" }, cross.indexOf(s.crossfadeSec),
            ) { i -> set { it.copy(crossfadeSec = cross[i]) } }
            Toggle("Пауза при отключении наушников", "Музыка не заиграет вслух, если наушники выпали.", s.pauseOnUnplug) { v ->
                set { it.copy(pauseOnUnplug = v) }
            }
        }

        Section("Оформление")
        Card {
            Choice("Тема", null, listOf("Горчичная", "Ночная", "Как в системе"), s.theme) { i -> set { it.copy(theme = i) } }
            val scales = listOf(1f, 1.15f, 1.3f)
            Choice("Размер текста", null, listOf("Обычный", "Крупный", "Очень крупный"), scales.indexOf(s.textScale)) { i ->
                set { it.copy(textScale = scales[i]) }
            }
        }

        Section("Библиотека")
        Card {
            val mins = listOf(0, 30, 60, 120)
            Choice(
                "Скрывать короткие записи", "Звонки, голосовые и звуки уведомлений.",
                listOf("Нет", "до 30 с", "до 1 мин", "до 2 мин"), mins.indexOf(s.minDurationSec),
            ) { i -> set { it.copy(minDurationSec = mins[i]) } }
            LinkRow(Icons.Rounded.Refresh, "Обновить библиотеку", songs(all.size)) {
                vm.loadLibrary(force = true)
            }
        }

        Section("Музыка с флешки")
        Card {
            val access = FolderScan.hasAccess()
            LinkRow(
                Icons.Rounded.Usb, if (access) "Найти на флешке" else "Разрешить доступ к флешке",
                when {
                    !access -> null
                    scan.running && scan.tagged < scan.found -> "теги: ${scan.tagged} из ${scan.found}"
                    scan.running -> "ищу…"
                    scan.found > 0 -> songs(scan.found)
                    else -> "не найдено"
                },
            ) { if (access) vm.rescan() else if (!openFileAccess(ctx)) pickFolder() }
            LinkRow(Icons.Rounded.CreateNewFolder, "Добавить папку вручную", null, pickFolder)
            trees.forEach { uri ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, tint = Tape.Brown, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        runCatching { FolderScan.docPath(android.provider.DocumentsContract.getTreeDocumentId(uri)) }.getOrDefault(uri.toString()),
                        Modifier.weight(1f), fontSize = 14.sp, color = Tape.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { vm.removeTree(uri) }) { Icon(Icons.Rounded.Close, "Убрать папку", tint = Tape.Brown) }
                }
            }
        }

        Section("Папки с музыкой")
        Text(
            "Снимите галочку, чтобы песни из папки не попадали в библиотеку.",
            Modifier.padding(horizontal = 24.dp), fontSize = 14.sp, color = Tape.Brown,
        )
        Spacer(Modifier.height(6.dp))
        val collator = remember { Collator.getInstance(Locale.forLanguageTag("ru")).apply { strength = Collator.PRIMARY } }
        val folders = remember(all) {
            all.groupBy { it.folderPath }.map { (path, list) -> Triple(path, list.first().folder, list.size) }
                .sortedWith(compareBy(collator) { it.second })
        }
        Card {
            if (folders.isEmpty()) Text("Папок пока нет.", Modifier.padding(16.dp), color = Tape.Brown)
            folders.forEach { (path, name, count) ->
                val on = path !in s.hiddenFolders
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { set { it.copy(hiddenFolders = if (on) it.hiddenFolders + path else it.hiddenFolders - path) } }
                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = Tape.Brown, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tape.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${songs(count)} · ${path.removePrefix("/storage/emulated/0/")}",
                            fontSize = 13.sp, color = Tape.Brown, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TapeSwitch(on) { v -> set { it.copy(hiddenFolders = if (v) it.hiddenFolders - path else it.hiddenFolders + path) } }
                }
            }
        }

        Section("Обновление")
        Card {
            LinkRow(
                Icons.Rounded.SystemUpdate,
                when (update) {
                    is Updater.State.Available -> "Обновить плеер"
                    Updater.State.Ready -> "Установить обновление"
                    else -> "Проверить обновление"
                },
                when (val u = update) {
                    Updater.State.Checking -> "проверяю…"
                    Updater.State.Latest -> "у вас последняя"
                    is Updater.State.Available -> "есть новая"
                    is Updater.State.Loading -> "${u.percent} %"
                    is Updater.State.Failed -> "не получилось"
                    else -> null
                },
            ) {
                when (update) {
                    is Updater.State.Available -> vm.downloadUpdate()
                    Updater.State.Ready -> Updater.install(ctx)
                    else -> vm.checkUpdate()
                }
            }
        }

        Text(
            "МузПлеер $version",
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 6.dp),
            fontFamily = Hand, fontSize = 22.sp, color = Tape.Brown,
        )
        SupportRow()
    }

    when (sheet) {
        SettingsSheet.Eq -> EqSheet { sheet = SettingsSheet.None }
        SettingsSheet.Timer -> TimerSheet { sheet = SettingsSheet.None }
        SettingsSheet.None -> {}
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, Modifier.padding(start = 24.dp, top = 18.dp, bottom = 6.dp),
        fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = Tape.Ink,
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Tape.Paper)
            .padding(vertical = 6.dp),
    ) { content() }
}

@Composable
fun TapeSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked, onChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Tape.Ink, checkedThumbColor = Tape.Paper,
            uncheckedTrackColor = Tape.PaperLine, uncheckedThumbColor = Tape.Brown, uncheckedBorderColor = Tape.Brown,
        ),
    )
}

@Composable
private fun Toggle(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = Tape.Ink)
            if (hint != null) Text(hint, fontSize = 13.5.sp, color = Tape.Brown)
        }
        TapeSwitch(checked, onChange)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Tape.Ink)
        Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f), fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = Tape.Ink)
        if (value != null) Text(value, fontSize = 14.sp, color = Tape.Brown)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tape.Brown)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Choice(title: String, hint: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = Tape.Ink)
        if (hint != null) Text(hint, fontSize = 13.5.sp, color = Tape.Brown)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { i, name ->
                val on = i == selected
                Text(
                    name,
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) Tape.Ink else Tape.PaperLine)
                        .clickable { onSelect(i) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = if (on) Tape.Paper else Tape.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
