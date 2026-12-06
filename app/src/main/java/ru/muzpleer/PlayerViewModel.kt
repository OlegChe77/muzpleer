package ru.muzpleer

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.muzpleer.data.Artwork
import ru.muzpleer.data.Library
import ru.muzpleer.data.NO_ARTIST
import ru.muzpleer.data.Prefs
import ru.muzpleer.data.Track
import ru.muzpleer.data.toMediaItem
import ru.muzpleer.lyrics.Lrc
import ru.muzpleer.lyrics.Lyrics
import ru.muzpleer.lyrics.LyricsRepo
import ru.muzpleer.lyrics.LyricsSource
import ru.muzpleer.lyrics.LyricsState
import ru.muzpleer.lyrics.Search
import ru.muzpleer.playback.PlaybackService
import ru.muzpleer.text.RawTrack
import ru.muzpleer.text.TrackResolver

sealed interface Detail {
    data class Artist(val name: String) : Detail
    data class Album(val id: Long, val name: String) : Detail
    data class Folder(val path: String, val name: String) : Detail
}

data class Now(
    val track: Track? = null,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val index: Int = 0,
    val count: Int = 0,
)

data class QueueEntry(val index: Int, val track: Track)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("player", Context.MODE_PRIVATE)

    /** Вся найденная музыка; [tracks] — она же без скрытых папок и коротких песен. */
    val allTracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks = MutableStateFlow<List<Track>>(emptyList())
    val loading = MutableStateFlow(false)
    val loaded = MutableStateFlow(false)
    val now = MutableStateFlow(Now())
    val queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val favorites = MutableStateFlow(
        prefs.getStringSet("fav", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet(),
    )

    // Навигация
    val showPlayer = MutableStateFlow(false)
    val showSettings = MutableStateFlow(false)
    val detail = MutableStateFlow<Detail?>(null)
    val tab = MutableStateFlow(0)
    val query = MutableStateFlow<String?>(null)

    /** Слова играющей песни (режим «Караоке»). */
    val lyrics = MutableStateFlow<LyricsState>(LyricsState.Off)
    private val lyricsRetry = MutableStateFlow(0)

    private var byKey: Map<String, Track> = emptyMap()
    private val extra = HashMap<String, Track>()
    private var controller: MediaController? = null
    private val controllerFuture: ListenableFuture<MediaController>
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var restored = false
    private var reloadJob: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!loaded.value) return
            reloadJob?.cancel()
            reloadJob = viewModelScope.launch { delay(2500); loadLibrary(force = true) }
        }
    }

    init {
        Prefs.init(app)
        viewModelScope.launch {
            val filter = Prefs.state.map { it.hiddenFolders to it.minDurationSec }.distinctUntilChanged()
            combine(allTracks, filter) { list, (hidden, min) ->
                list.filter { it.folderPath !in hidden && it.durationMs >= min * 1000L }
            }.collect { tracks.value = it }
        }
        viewModelScope.launch {
            combine(
                now.map { it.track }.distinctUntilChanged { a, b -> a?.key == b?.key },
                Prefs.state.map { it.lyrics }.distinctUntilChanged(),
                lyricsRetry,
            ) { t, on, _ -> t to on }.collectLatest { (t, on) ->
                if (!on || t == null) { lyrics.value = LyricsState.Off; return@collectLatest }
                lyrics.value = LyricsState.Loading
                findLyrics(t)
            }
        }
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(app, token).buildAsync()
        controllerFuture.addListener({
            val c = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                        rebuildQueue()
                    }
                    syncNow()
                    if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) saveState()
                }
            })
            rebuildQueue(); syncNow(); tryRestore()
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(app))

        viewModelScope.launch {
            while (true) {
                delay(250)
                val c = controller ?: continue
                if (c.isPlaying) now.update { it.copy(position = c.currentPosition, duration = c.duration.coerceAtLeast(0)) }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(10_000)
                if (controller?.isPlaying == true) saveState()
            }
        }
        app.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
    }

    override fun onCleared() {
        saveState()
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        MediaController.releaseFuture(controllerFuture)
    }

    // ---------- библиотека ----------

    fun loadLibrary(force: Boolean = false) {
        if (loading.value || (loaded.value && !force)) return
        loading.value = true
        viewModelScope.launch {
            val list = runCatching { Library.load(getApplication()) }.getOrDefault(allTracks.value)
            if (force) Artwork.forget()
            byKey = list.associateBy { it.key }
            allTracks.value = list
            loading.value = false
            loaded.value = true
            rebuildQueue(); syncNow(); tryRestore()
        }
    }

    private fun trackFor(item: MediaItem): Track {
        byKey[item.mediaId]?.let { return it }
        extra[item.mediaId]?.let { return it }
        val md = item.mediaMetadata
        val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri ?: Uri.EMPTY
        return Track(
            key = item.mediaId, id = item.mediaId.toLongOrNull() ?: -1, uri = uri,
            title = md.title?.toString() ?: "Без названия", artist = md.artist?.toString() ?: NO_ARTIST,
            album = md.albumTitle?.toString() ?: "", albumId = -1, durationMs = 0, folder = "", folderPath = "",
            trackNo = 0, year = 0, dateAdded = 0,
        )
    }

    // ---------- состояние плеера ----------

    private fun syncNow() {
        val c = controller ?: return
        now.value = Now(
            track = c.currentMediaItem?.let(::trackFor),
            playing = c.isPlaying,
            position = c.currentPosition,
            duration = c.duration.coerceAtLeast(0),
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            index = c.currentMediaItemIndex,
            count = c.mediaItemCount,
        )
    }

    private fun rebuildQueue() {
        val c = controller ?: return
        val tl = c.currentTimeline
        val list = ArrayList<QueueEntry>(tl.windowCount)
        if (!tl.isEmpty) {
            var i = tl.getFirstWindowIndex(c.shuffleModeEnabled)
            while (i != C.INDEX_UNSET && list.size < tl.windowCount) {
                list += QueueEntry(i, trackFor(c.getMediaItemAt(i)))
                i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            }
        }
        queue.value = list
    }

    private fun saveState() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val ids = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).mediaId.toLongOrNull() }
        if (ids.size != c.mediaItemCount) return
        prefs.edit()
            .putString("q", ids.joinToString(","))
            .putInt("qi", c.currentMediaItemIndex)
            .putLong("qp", c.currentPosition)
            .putBoolean("shuffle", c.shuffleModeEnabled)
            .putInt("repeat", c.repeatMode)
            .apply()
    }

    private fun tryRestore() {
        val c = controller ?: return
        if (restored || !loaded.value) return
        restored = true
        if (c.mediaItemCount > 0) return
        val ids = prefs.getString("q", null)?.split(',') ?: return
        val idx = prefs.getInt("qi", 0)
        val savedKey = ids.getOrNull(idx)
        val items = ids.mapNotNull { byKey[it] }
        if (items.isEmpty()) return
        val start = items.indexOfFirst { it.key == savedKey }
        c.setMediaItems(items.map { it.toMediaItem() }, start.coerceAtLeast(0), if (start >= 0) prefs.getLong("qp", 0) else 0)
        c.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
        c.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
        c.prepare()
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else pending += block
    }

    // ---------- действия ----------

    fun playList(list: List<Track>, start: Int, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        withController { c ->
            val idx = if (shuffle) list.indices.random() else start.coerceIn(list.indices)
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(list.map { it.toMediaItem() }, idx, 0L)
            c.prepare()
            c.play()
        }
    }

    fun toggle() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun play() = withController { c -> if (!c.isPlaying) toggle() }
    fun pause() = withController { it.pause() }
    fun next() = withController { it.seekToNextMediaItem() }
    fun prev() = withController { c -> if (c.currentPosition > 3000) c.seekTo(0) else c.seekToPreviousMediaItem() }

    fun seekTo(ms: Long) = withController { c ->
        c.seekTo(ms)
        now.update { it.copy(position = ms) }
    }

    fun setLyrics(on: Boolean) = Prefs.update { it.copy(lyrics = on) }

    /** Поискать слова ещё раз (например, после включения интернета или доступа к файлам). */
    fun retryLyrics() = lyricsRetry.update { it + 1 }

    /**
     * Слова песни: сначала свои (.lrc, теги, кэш), потом интернет. Пока песня играет, поиск повторяется
     * с паузами, пока не найдутся слова с таймингом (обычный текст показываем, но ищем дальше).
     * Без интернета — тихо ждём и пробуем снова.
     */
    private suspend fun findLyrics(t: Track) {
        val app = getApplication<Application>()
        val loc = withContext(Dispatchers.IO) { runCatching { LyricsRepo.local(app, t) }.getOrNull() }
            ?: LyricsRepo.Local(null, null, noFileAccess = false, query = null)
        var have: Pair<Lyrics, LyricsSource>? = loc.lyrics?.let { it to loc.source!! }
        var offline = false
        fun show(s: Search) {
            val h = have
            lyrics.value = if (h != null) LyricsState.Ready(h.first, h.second, s)
            else LyricsState.None(offline, loc.noFileAccess, s)
        }
        val q = loc.query
        if (have?.first?.synced == true || q == null) { show(Search.Done); return }
        var tries = 0
        while (true) {
            show(Search.Now)
            val r = withContext(Dispatchers.IO) {
                runCatching { LyricsRepo.online(app, t, q, needSynced = have != null) }.getOrNull()
            }
            val hit = r?.hit?.let { Lrc.parse(it.text) }
            if (hit != null && (hit.synced || have == null)) have = hit to r.source!!
            if (have?.first?.synced == true) { show(Search.Done); return }
            offline = r?.offline == true
            show(Search.Later)
            // Без связи — пробуем часто (дёшево: сразу ошибка); нашлось не всё — реже.
            val wait = if (offline) minOf(15_000L shl minOf(tries, 4), 240_000L) else if (tries == 0) 600_000L else 1_800_000L
            tries++
            delay(wait)
        }
    }

    fun setSpeed(speed: Float) = Prefs.update { it.copy(speed = speed) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun jumpTo(index: Int) = withController { c -> c.seekTo(index, 0); c.play() }
    fun removeAt(index: Int) = withController { it.removeMediaItem(index) }

    fun playNext(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) playList(listOf(t), 0)
        else c.addMediaItem(c.currentMediaItemIndex + 1, t.toMediaItem())
    }

    fun enqueue(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) playList(listOf(t), 0) else c.addMediaItem(t.toMediaItem())
    }

    fun toggleFavorite(t: Track) {
        if (t.id < 0) return
        val set = favorites.value.toMutableSet()
        if (!set.add(t.id)) set.remove(t.id)
        favorites.value = set
        prefs.edit().putStringSet("fav", set.map { it.toString() }.toSet()).apply()
    }

    /** Файл, открытый из проводника или мессенджера. */
    fun openExternal(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val t = withContext(Dispatchers.IO) {
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Файл"
                var title: String? = null
                var artist: String? = null
                var album: String? = null
                var dur = 0L
                val mmr = MediaMetadataRetriever()
                runCatching {
                    mmr.setDataSource(ctx, uri)
                    title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                }
                runCatching { mmr.release() }
                val r = TrackResolver.resolveAll(listOf(RawTrack(title, artist, album, name))).first()
                Track(
                    key = "ext:$uri", id = -1, uri = uri, title = r.title, artist = r.artist ?: NO_ARTIST,
                    album = r.album ?: "", albumId = -1, durationMs = dur, folder = "", folderPath = "",
                    trackNo = r.trackNo, year = r.year, dateAdded = 0,
                )
            }
            extra[t.key] = t
            playList(listOf(t), 0)
            showPlayer.value = true
        }
    }
}
