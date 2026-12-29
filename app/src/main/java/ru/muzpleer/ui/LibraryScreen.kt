package ru.muzpleer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import ru.muzpleer.data.AppSettings
import ru.muzpleer.data.FolderScan
import ru.muzpleer.data.Prefs
import ru.muzpleer.data.Radio
import ru.muzpleer.Detail
import ru.muzpleer.PlayerViewModel
import ru.muzpleer.data.NO_ARTIST
import ru.muzpleer.data.Track
import java.text.Collator
import java.util.Locale

private val TABS = listOf("Песни", "Любимые", "Исполнители", "Альбомы", "Папки", "Радио")
private const val RADIO_TAB = 5

/** Порядок вкладок на экране: радио — третьим, чтобы было видно без прокрутки. */
private val TAB_ORDER = listOf(0, 1, RADIO_TAB, 2, 3, 4)

private class Group(val key: String, val title: String, val subtitle: String, val tracks: List<Track>, val detail: Detail)

private fun norm(s: String) = s.lowercase().replace('ё', 'е')

@Composable
fun LibraryScreen(vm: PlayerViewModel) {
    val tracks by vm.tracks.collectAsState()
    val loading by vm.loading.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val now by vm.now.collectAsState()
    val favs by vm.favorites.collectAsState()
    val tab by vm.tab.collectAsState()
    val detail by vm.detail.collectAsState()
    val query by vm.query.collectAsState()
    val settings by Prefs.state.collectAsState()
    val all by vm.allTracks.collectAsState()
    val usbLocked by vm.usbLocked.collectAsState()
    val scan by FolderScan.state.collectAsState()
    val ctx = LocalContext.current
    val pickFolder = rememberFolderPicker(vm)
    val allowFiles = { if (!openFileAccess(ctx)) pickFolder() }
    // Если система сама занесла песни с флешки в каталог, просить доступ незачем.
    val usbSeen = remember(all) { all.any { it.folderPath.startsWith("/storage/") && !it.folderPath.startsWith("/storage/emulated") } }

    BackHandler(detail != null) { vm.detail.value = null }
    BackHandler(detail == null && query != null) { vm.query.value = null }

    val collator = remember { Collator.getInstance(Locale.forLanguageTag("ru")).apply { strength = Collator.PRIMARY } }
    val byTitle = remember(tracks) { tracks.sortedWith(compareBy(collator) { it.title }) }
    val songSort = settings.songSort
    val sorted = remember(byTitle, songSort) {
        when (songSort) {
            1 -> byTitle.sortedWith(compareBy<Track> { it.artist == NO_ARTIST }.thenBy(collator) { it.artist })
            2 -> byTitle.sortedByDescending { it.dateAdded }
            3 -> byTitle.sortedByDescending { it.durationMs }
            else -> byTitle
        }
    }
    // Буквы для алфавитной полосы: только когда список идёт по алфавиту.
    val songLetter: ((Track) -> String)? = when (songSort) {
        0 -> { t -> t.title }
        1 -> { t -> t.artist }
        else -> null
    }
    val bySize = settings.groupSort == 1
    fun List<Group>.ordered() = if (bySize) sortedByDescending { it.tracks.size } else this
    val artists = remember(tracks, bySize) {
        tracks.groupBy { it.artist }.map { (name, list) ->
            Group(name, name, songs(list.size), list.sortedWith(compareBy<Track>({ it.album }, { it.trackNo }).thenBy(collator) { it.title }), Detail.Artist(name))
        }.sortedWith(compareBy<Group> { it.title == NO_ARTIST }.thenBy(collator) { it.title }).ordered()
    }
    val albums = remember(tracks, bySize) {
        tracks.groupBy { it.albumId }.map { (id, list) ->
            val artist = list.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key ?: ""
            Group("a$id", list.first().album, artist, list.sortedWith(compareBy<Track> { it.trackNo }.thenBy(collator) { it.title }), Detail.Album(id, list.first().album))
        }.sortedWith(compareBy(collator) { it.title }).ordered()
    }
    val folders = remember(tracks, bySize) {
        tracks.groupBy { it.folderPath }.map { (path, list) ->
            val name = list.first().folder
            Group(path, name, path.removePrefix("/storage/emulated/0/"), list.sortedWith(compareBy(collator) { it.title }), Detail.Folder(path, name))
        }.sortedWith(compareBy(collator) { it.title }).ordered()
    }

    val currentKey = now.track?.key
    val hasMini = now.track != null
    val rowFor: @Composable (Track, List<Track>, Int, Boolean) -> Unit = { t, list, i, numbered ->
        TrackRow(
            t, t.key == currentKey,
            onClick = { vm.playList(list, i) },
            onPlayNext = { vm.playNext(t) },
            onEnqueue = { vm.enqueue(t) },
            onArtist = if (t.artist != NO_ARTIST) ({ vm.query.value = null; vm.detail.value = Detail.Artist(t.artist) }) else null,
            onAlbum = if (t.albumId != -1L) ({ vm.query.value = null; vm.detail.value = Detail.Album(t.albumId, t.album) }) else null,
            favorite = t.id in favs,
            onFavorite = { vm.toggleFavorite(t) },
            showNumber = numbered,
        )
    }

    Box(Modifier.fillMaxSize().background(Tape.Mustard)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val d = detail
            when {
                d != null -> {
                    val (title, list, numbered) = when (d) {
                        is Detail.Artist -> Triple(d.name, artists.firstOrNull { it.detail == d }?.tracks.orEmpty(), false)
                        is Detail.Album -> Triple(d.name, albums.firstOrNull { it.detail == d }?.tracks.orEmpty(), true)
                        is Detail.Folder -> Triple(d.name, folders.firstOrNull { it.detail == d }?.tracks.orEmpty(), false)
                    }
                    DetailHeader(title, list, onBack = { vm.detail.value = null }, onPlay = { vm.playList(list, 0) }, onShuffle = { vm.playList(list, 0, shuffle = true) })
                    TrackList(hasMini) {
                        itemsIndexed(list, key = { _, t -> t.key }) { i, t -> rowFor(t, list, i, numbered) }
                    }
                }
                query != null -> {
                    SearchBar(query!!, { vm.query.value = it }, { vm.query.value = null })
                    val q = norm(query!!.trim())
                    val found = remember(q, byTitle) {
                        if (q.isEmpty()) emptyList() else byTitle.filter { norm(it.title).contains(q) || norm(it.artist).contains(q) || norm(it.album).contains(q) }
                    }
                    TrackList(hasMini) {
                        if (q.isNotEmpty() && found.isEmpty()) item { Hint("Ничего не нашлось по запросу «${query!!.trim()}».") }
                        itemsIndexed(found, key = { _, t -> t.key }) { i, t -> rowFor(t, found, i, false) }
                    }
                }
                else -> {
                    Header(
                        count = tracks.size,
                        songsTab = tab <= 1,
                        sortable = tab != RADIO_TAB,
                        settings = settings,
                        onSearch = { vm.query.value = "" },
                        onSettings = { vm.showSettings.value = true },
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TAB_ORDER.forEach { i ->
                            val name = TABS[i]
                            DeckKey({ vm.tab.value = i }, name, Modifier.width(if (name.length > 7) 132.dp else 100.dp), latched = tab == i, height = 48.dp) {
                                Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    UpdateNotice(vm)
                    if (tab != RADIO_TAB && usbLocked && !usbSeen && !settings.usbHintHidden) {
                        UsbNotice(allowFiles) { Prefs.update { it.copy(usbHintHidden = true) } }
                    }
                    when {
                        tab == RADIO_TAB -> TrackList(hasMini) {
                            itemsIndexed(Radio.STATIONS, key = { _, s -> s.id }) { i, s ->
                                val current = currentKey == Radio.PREFIX + s.id
                                StationRow(s, current, now.track?.artist) { if (current) vm.toggle() else vm.playRadio(i) }
                            }
                        }
                        !loaded && loading -> Hint("Ищу музыку на телефоне…")
                        loaded && tracks.isEmpty() && scan.running -> Hint("Ищу музыку на флешке…")
                        loaded && tracks.isEmpty() -> Column {
                            Hint("Музыки не нашлось. Положите файлы в папку Music или Download, вставьте флешку или выберите папку сами. Проверьте и скрытые папки в настройках.")
                            DeckKey(pickFolder, "Выбрать папку с музыкой", Modifier.padding(horizontal = 28.dp).width(240.dp), height = 52.dp) {
                                Text("Выбрать папку", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        else -> key(tab) {
                            when (tab) {
                                0 -> TrackList(hasMini, songLetter?.let { f -> sorted.map(f) }, offset = 1) {
                                    item { PlayAllRow({ vm.playList(sorted, 0) }, { vm.playList(sorted, 0, shuffle = true) }) }
                                    itemsIndexed(sorted, key = { _, t -> t.key }) { i, t -> rowFor(t, sorted, i, false) }
                                }
                                1 -> {
                                    val fav = remember(sorted, favs) { sorted.filter { it.id in favs } }
                                    TrackList(hasMini, songLetter?.let { f -> fav.map(f) }, offset = 1) {
                                        if (fav.isEmpty()) item { Hint("Здесь будут любимые песни. Отметьте сердечком на экране плеера или в меню песни.") }
                                        else item { PlayAllRow({ vm.playList(fav, 0) }, { vm.playList(fav, 0, shuffle = true) }) }
                                        itemsIndexed(fav, key = { _, t -> t.key }) { i, t -> rowFor(t, fav, i, false) }
                                    }
                                }
                                else -> {
                                    val groups = when (tab) { 2 -> artists; 3 -> albums; else -> folders }
                                    TrackList(hasMini, if (bySize) null else groups.map { it.title }) {
                                        items(groups, key = { it.key }) { g -> GroupRow(g, tab) { vm.detail.value = g.detail } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val t = now.track
        if (t != null) {
            MiniPlayer(
                t, now.playing,
                progress = if (now.duration > 0) now.position.toFloat() / now.duration else 0f,
                onOpen = { vm.showPlayer.value = true },
                onToggle = vm::toggle,
                onNext = vm::next,
                onPrev = vm::prev,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

/** Список; если даны [letters] (по одной строке на пункт после [offset] шапочных), справа — алфавитная полоса. */
@Composable
private fun TrackList(hasMini: Boolean, letters: List<String>? = null, offset: Int = 0, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val bottom = if (hasMini) 100.dp else 24.dp
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            state = state,
            contentPadding = PaddingValues(bottom = bottom),
            content = {
                content()
                item { Spacer(Modifier.navigationBarsPadding()) }
            },
        )
        if (letters != null && letters.size > 30) {
            AlphabetBar(letters, Modifier.fillMaxHeight().navigationBarsPadding().padding(top = 4.dp, bottom = bottom)) { i ->
                scope.launch { state.scrollToItem(i + offset) }
            }
        }
    }
}

private fun initial(s: String): Char {
    val c = s.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: return '#'
    return when {
        c == 'Ё' -> 'Е'
        c.isLetter() -> c
        else -> '#'
    }
}

/** Алфавитная полоса: ведёте пальцем — список прыгает к песням на эту букву. */
@Composable
private fun AlphabetBar(keys: List<String>, modifier: Modifier, onJump: (Int) -> Unit) {
    val marks = remember(keys) {
        val first = LinkedHashMap<Char, Int>()
        keys.forEachIndexed { i, k -> first.getOrPut(initial(k)) { i } }
        first.entries.map { it.key to it.value }
    }
    var active by remember { mutableStateOf<Char?>(null) }
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(modifier.width(28.dp)) {
        val rowH = with(LocalDensity.current) { 14.sp.toDp() }
        val step = ((rowH * marks.size) / maxHeight).toInt() + 1
        Column(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Алфавитный указатель" }
                .pointerInput(marks) {
                    fun pick(y: Float) {
                        val m = marks[(y / size.height * marks.size).toInt().coerceIn(marks.indices)]
                        if (active != m.first) {
                            active = m.first
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onJump(m.second)
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        pick(down.position.y)
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            ch.consume()
                            pick(ch.position.y)
                        }
                        active = null
                    }
                },
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            marks.forEachIndexed { i, (c, _) ->
                if (i % step == 0) {
                    Text(
                        c.toString(), fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                        color = if (c == active) Tape.Red else Tape.Brown,
                    )
                }
            }
        }
        val a = active
        if (a != null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(x = (-72).dp)
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Tape.Shell),
                contentAlignment = Alignment.Center,
            ) { Text(a.toString(), color = Tape.Cream, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Header(count: Int, songsTab: Boolean, sortable: Boolean, settings: AppSettings, onSearch: () -> Unit, onSettings: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 4.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Моя музыка", fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 40.sp, color = Tape.Ink, lineHeight = 40.sp)
            if (count > 0) Text(songs(count), fontSize = 14.sp, color = Tape.Brown)
        }
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "Поиск", tint = Tape.Ink) }
        if (sortable) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Сортировка", tint = Tape.Ink) }
            DropdownMenu(menu, { menu = false }, containerColor = Tape.Paper) {
                val (options, selected) = if (songsTab) {
                    listOf("По названию", "По исполнителю", "Сначала новые", "Сначала длинные") to settings.songSort
                } else {
                    listOf("По алфавиту", "Сначала большие") to settings.groupSort
                }
                options.forEachIndexed { i, name ->
                    DropdownMenuItem(
                        { Text(name, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal, color = Tape.Ink) },
                        {
                            menu = false
                            Prefs.update { if (songsTab) it.copy(songSort = i) else it.copy(groupSort = i) }
                        },
                        leadingIcon = { if (i == selected) Icon(Icons.Rounded.Check, null, tint = Tape.Red) else Spacer(Modifier.size(24.dp)) },
                    )
                }
            }
        }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Настройки", tint = Tape.Ink) }
    }
}

@Composable
private fun SearchBar(value: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Tape.Paper)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Tape.Brown)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Песня, исполнитель или альбом", color = Tape.Brown.copy(alpha = 0.7f), fontSize = 16.sp)
            BasicTextField(
                value, onChange,
                Modifier.fillMaxWidth().focusRequester(focus),
                singleLine = true,
                textStyle = TextStyle(fontFamily = Rubik, fontSize = 16.sp, color = Tape.Ink),
                cursorBrush = SolidColor(Tape.Red),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Закрыть поиск", tint = Tape.Ink) }
    }
}

@Composable
private fun DetailHeader(title: String, list: List<Track>, onBack: () -> Unit, onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад", tint = Tape.Ink) }
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 36.sp, color = Tape.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${songs(list.size)}, ${formatTime(list.sumOf { it.durationMs })}", fontSize = 13.sp, color = Tape.Brown)
        }
    }
    PlayAllRow(onPlay, onShuffle)
}

@Composable
private fun PlayAllRow(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DeckKey(onPlay, "Слушать все", Modifier.weight(1f), height = 50.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp))
                Text("Слушать", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
        DeckKey(onShuffle, "Вперемешку", Modifier.weight(1f), height = 50.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(6.dp))
                Text("Вперемешку", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun GroupRow(g: Group, tab: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab == 3) {
            Cover(g.tracks.first(), 52.dp)
        } else {
            val icon: ImageVector = if (tab == 2) Icons.Rounded.Person else Icons.Rounded.Folder
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)).background(Tape.Paper.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Tape.Brown)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Tape.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (tab == 3) "${g.subtitle}, ${songs(g.tracks.size)}" else if (tab == 4) "${songs(g.tracks.size)} · ${g.subtitle}" else g.subtitle,
                fontSize = 14.5.sp, color = Tape.Brown, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(28.dp),
        fontFamily = Hand, fontSize = 24.sp, lineHeight = 28.sp, color = Tape.Ink,
    )
}
