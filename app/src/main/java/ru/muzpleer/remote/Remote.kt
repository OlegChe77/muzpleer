package ru.muzpleer.remote

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.muzpleer.data.QueueStore
import ru.muzpleer.data.Radio
import ru.muzpleer.playback.PlaybackService

/** Что играет — для виджета и плитки. Последняя песня сохраняется, чтобы пережить закрытие процесса. */
object NowInfo {
    data class Info(val title: String?, val artist: String?, val playing: Boolean)

    private val _state = MutableStateFlow<Info?>(null)
    val state: StateFlow<Info?> = _state

    fun get(ctx: Context): Info = _state.value ?: run {
        val p = ctx.applicationContext.getSharedPreferences("now", Context.MODE_PRIVATE)
        Info(p.getString("title", null), p.getString("artist", null), false)
    }

    fun set(ctx: Context, title: String?, artist: String?, playing: Boolean) {
        val info = Info(title, artist, playing)
        if (_state.value == info) return
        _state.value = info
        ctx.applicationContext.getSharedPreferences("now", Context.MODE_PRIVATE).edit()
            .putString("title", title).putString("artist", artist).apply()
    }
}

/** Команды плееру из виджета и плитки: подключаемся к сервису, отдаём команду, отключаемся. */
object Remote {
    const val TOGGLE = "ru.muzpleer.TOGGLE"
    const val NEXT = "ru.muzpleer.NEXT"
    const val PREV = "ru.muzpleer.PREV"

    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()

    fun send(ctx: Context, action: String, onDone: () -> Unit = {}) {
        val app = ctx.applicationContext
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull()
            fun finish() = main.postDelayed({ MediaController.releaseFuture(future); onDone() }, 700)
            if (c == null) { onDone(); return@addListener }
            when (action) {
                NEXT -> { c.seekToNextMediaItem(); finish() }
                PREV -> { if (c.currentPosition > 3000 && !Radio.isRadio(c.currentMediaItem?.mediaId)) c.seekTo(0) else c.seekToPreviousMediaItem(); finish() }
                else -> when {
                    c.isPlaying -> { c.pause(); finish() }
                    c.mediaItemCount > 0 -> {
                        if (c.playbackState == Player.STATE_IDLE) c.prepare()
                        if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
                        c.play(); finish()
                    }
                    else -> scope.launch {
                        val r = runCatching { QueueStore.restore(app) }.getOrNull()
                        if (r != null) {
                            c.setMediaItems(r.mediaItems, r.startIndex, r.startPositionMs)
                            c.prepare()
                            c.play()
                        }
                        finish()
                    }
                }
            }
        }, ContextCompat.getMainExecutor(app))
    }
}
