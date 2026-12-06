package ru.muzpleer.remote

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.muzpleer.MainActivity
import ru.muzpleer.data.QueueStore

/** Плитка в шторке: играть / пауза, подпись — текущая песня. */
class MuzTile : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        val s = MainScope().also { scope = it }
        s.launch { NowInfo.state.collect { render() } }
        render()
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    private fun render() {
        val tile = qsTile ?: return
        val info = NowInfo.get(this)
        tile.state = if (info.playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "МузПлеер"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = info.title ?: "Пауза"
        tile.contentDescription = if (info.playing) "Пауза: ${info.title}" else "Играть"
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (NowInfo.state.value == null && !QueueStore.hasSaved(this)) {
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }
        Remote.send(this, Remote.TOGGLE) { render() }
    }
}
