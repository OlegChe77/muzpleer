package ru.muzpleer.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.quicksettings.TileService
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.muzpleer.MainActivity
import ru.muzpleer.data.AppSettings
import ru.muzpleer.data.Prefs
import ru.muzpleer.data.QueueStore
import ru.muzpleer.data.Radio
import ru.muzpleer.playback.fx.FxProcessor
import ru.muzpleer.remote.MuzTile
import ru.muzpleer.remote.MuzWidget
import ru.muzpleer.remote.NowInfo
import ru.muzpleer.text.TextFix

/** Держит плеер в фоне: уведомление, кнопки на наушниках, экран блокировки, виджет и плитка. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())

    // Плавная громкость: нарастание с момента rampStart за rampMs, затухание в конце песни.
    private var rampStart = 0L
    private var rampMs = 0L
    private val fader = object : Runnable {
        override fun run() {
            val p = Playback.player ?: return
            p.volume = targetVolume(p, Prefs.state.value)
            if (p.isPlaying) handler.postDelayed(this, 50)
        }
    }

    // Радио: связь пропала или сервер закрыл поток — переподключаемся, с растущей паузой.
    private var retries = 0
    private var pausedAt = 0L
    private val reconnect = Runnable {
        val p = Playback.player ?: return@Runnable
        if (!p.playWhenReady || !onRadio(p)) return@Runnable
        if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
            p.seekToDefaultPosition()
            p.prepare()
        }
    }

    private fun onRadio(p: Player) = Radio.isRadio(p.currentMediaItem?.mediaId)

    private fun scheduleReconnect() {
        handler.removeCallbacks(reconnect)
        handler.postDelayed(reconnect, minOf(2000L shl minOf(retries++, 4), 30_000L))
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        AudioFx.init(this)
        // Свой эквалайзер/караоке — звено в цепочке обработки звука ExoPlayer.
        // Float-вывод не включаем: иначе плеер пропускает звенья обработки.
        val fx = FxProcessor({ AudioFx.state.value }, { ch -> handler.post { AudioFx.onChannels(ch) } })
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(fx))
                .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(Prefs.state.value.pauseOnUnplug)
            .setWakeMode(C.WAKE_MODE_NETWORK) // радио: не засыпать и Wi-Fi
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Radio.song.value = null
                retries = 0
                apply(player, Prefs.state.value)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && !Radio.isRadio(mediaItem?.mediaId)) {
                    SleepTimer.onTrackEnded()
                    val cf = Prefs.state.value.crossfadeSec
                    if (cf > 0) startRamp(cf * 1000L)
                }
            }

            override fun onMetadata(metadata: Metadata) {
                if (!onRadio(player)) return
                for (i in 0 until metadata.length()) {
                    val icy = metadata.get(i) as? IcyInfo ?: continue
                    Radio.song.value = TextFix.fix(icy.title).trim(' ', '-').takeIf { it.isNotEmpty() }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (onRadio(player)) scheduleReconnect()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && onRadio(player)) scheduleReconnect()
            }

            // Поток закончился сам: остаёмся на той же станции, а не переходим к следующей.
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && Radio.isRadio(old.mediaItem?.mediaId) &&
                    old.mediaItemIndex != new.mediaItemIndex
                ) player.seekToDefaultPosition(old.mediaItemIndex)
            }

            // После паузы радио продолжается с эфира, а не с запомненного места.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) {
                    pausedAt = SystemClock.elapsedRealtime()
                } else if (onRadio(player) && pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > 5000) {
                    player.seekToDefaultPosition()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    retries = 0
                    val fade = Prefs.state.value.fadeInMs
                    if (fade > 0) {
                        startRamp(fade.toLong())
                        player.volume = 0f
                    }
                    handler.removeCallbacks(fader)
                    handler.post(fader)
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED,
                    )
                ) publishNow(player)
            }
        })
        Playback.player = player
        scope.launch { Prefs.state.collect { apply(player, it) } }

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { item ->
                        val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
                        if (uri == null) item else item.buildUpon().setUri(uri).build()
                    }.toMutableList(),
                )

                // Кнопка «играть» на наушниках или в системе, когда очередь пуста: продолжить с места.
                override fun onPlaybackResumption(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    isForPlayback: Boolean,
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    val f = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                    scope.launch {
                        val r = runCatching { QueueStore.restore(this@PlaybackService) }.getOrNull()
                        if (r != null) f.set(r) else f.setException(UnsupportedOperationException("Нет сохранённой очереди"))
                    }
                    return f
                }
            })
            .build()
    }

    private fun apply(p: ExoPlayer, s: AppSettings) {
        p.setHandleAudioBecomingNoisy(s.pauseOnUnplug)
        val radio = onRadio(p) // прямой эфир не ускорить: кончится запас
        val speed = if (radio) 1f else s.speed
        if (p.playbackParameters.speed != speed) p.playbackParameters = PlaybackParameters(speed)
        p.skipSilenceEnabled = s.skipSilence && !radio
        if (s.fadeInMs == 0 && s.crossfadeSec == 0) p.volume = 1f
    }

    private fun startRamp(ms: Long) {
        rampStart = SystemClock.elapsedRealtime()
        rampMs = ms
    }

    private fun targetVolume(p: ExoPlayer, s: AppSettings): Float {
        var v = 1f
        if (rampMs > 0) {
            val t = (SystemClock.elapsedRealtime() - rampStart).toFloat() / rampMs
            if (t >= 1f) rampMs = 0 else v = minOf(v, t.coerceAtLeast(0f))
        }
        val cf = s.crossfadeSec * 1000L
        val dur = p.duration
        if (cf > 0 && dur != C.TIME_UNSET && dur > cf * 2 && p.hasNextMediaItem() && !p.pauseAtEndOfMediaItems) {
            val left = (dur - p.currentPosition) / p.playbackParameters.speed
            if (left < cf) v = minOf(v, (left / cf).coerceIn(0f, 1f))
        }
        return v
    }

    private fun publishNow(p: Player) {
        val md = p.mediaMetadata
        val title = md.title?.toString()
        val artist = md.artist?.toString()
        NowInfo.set(this, title, artist, p.isPlaying)
        MuzWidget.push(this)
        runCatching { TileService.requestListeningState(this, ComponentName(this, MuzTile::class.java)) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(fader)
        handler.removeCallbacks(reconnect)
        scope.cancel()
        SleepTimer.cancel()
        Playback.player = null
        session?.player?.let { NowInfo.set(this, it.mediaMetadata.title?.toString(), it.mediaMetadata.artist?.toString(), false) }
        MuzWidget.push(this)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** Плеер для таймера сна и эквалайзера (тот же процесс). */
object Playback {
    @Volatile var player: ExoPlayer? = null
}
