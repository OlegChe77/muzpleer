package ru.muzpleer.remote

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import ru.muzpleer.MainActivity
import ru.muzpleer.R

/** Виджет 4×1: песня и три клавиши. */
class MuzWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = push(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        when (val a = intent.action) {
            Remote.TOGGLE, Remote.NEXT, Remote.PREV -> {
                val pending = goAsync()
                Remote.send(ctx, a) { pending.finish() }
            }
            else -> super.onReceive(ctx, intent)
        }
    }

    companion object {
        fun push(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(ctx, MuzWidget::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return
            val info = NowInfo.get(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.w_title, info.title ?: "МузПлеер")
            v.setTextViewText(R.id.w_artist, info.artist ?: if (info.title == null) "Нажмите ▶, чтобы продолжить" else "")
            v.setImageViewResource(R.id.w_play, if (info.playing) R.drawable.ic_pause else R.drawable.ic_play)
            v.setContentDescription(R.id.w_play, if (info.playing) "Пауза" else "Играть")
            v.setOnClickPendingIntent(R.id.w_prev, action(ctx, Remote.PREV, 1))
            v.setOnClickPendingIntent(R.id.w_play, action(ctx, Remote.TOGGLE, 2))
            v.setOnClickPendingIntent(R.id.w_next, action(ctx, Remote.NEXT, 3))
            v.setOnClickPendingIntent(
                R.id.w_text,
                PendingIntent.getActivity(
                    ctx, 4, Intent(ctx, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            manager.updateAppWidget(ids, v)
        }

        private fun action(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, MuzWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
