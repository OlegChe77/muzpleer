package ru.muzpleer.playback

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Таймер сна: пауза через N минут или в конце текущей песни. */
object SleepTimer {
    sealed interface State {
        data object Off : State
        data class At(val endsAt: Long) : State
        data object EndOfTrack : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state

    private val handler = Handler(Looper.getMainLooper())
    private val fire = Runnable {
        Playback.player?.pause()
        _state.value = State.Off
    }

    fun start(minutes: Int) {
        cancel()
        val ms = minutes * 60_000L
        _state.value = State.At(System.currentTimeMillis() + ms)
        handler.postDelayed(fire, ms)
    }

    fun endOfTrack() {
        cancel()
        Playback.player?.pauseAtEndOfMediaItems = true
        _state.value = State.EndOfTrack
    }

    fun onTrackEnded() {
        if (_state.value == State.EndOfTrack) cancel()
    }

    fun cancel() {
        handler.removeCallbacks(fire)
        Playback.player?.pauseAtEndOfMediaItems = false
        _state.value = State.Off
    }
}
