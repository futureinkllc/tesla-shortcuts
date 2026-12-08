package com.futureink.teslashortcuts.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.futureink.teslashortcuts.R
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.run.RunService
import com.futureink.teslashortcuts.run.ShortcutIcons

/** A 1x1 home-screen widget that runs one shortcut on tap. */
class ShortcutWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(context, manager, it) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val editor = prefs(context).edit()
        ids.forEach { editor.remove(key(it)) }
        editor.apply()
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        private fun key(widgetId: Int) = "widget_$widgetId"

        fun bind(context: Context, widgetId: Int, shortcutId: String) {
            prefs(context).edit().putString(key(widgetId), shortcutId).apply()
            update(context, AppWidgetManager.getInstance(context), widgetId)
        }

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, ShortcutWidget::class.java)).forEach {
                update(context, manager, it)
            }
        }

        fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_shortcut)
            val shortcutId = prefs(context).getString(key(widgetId), null)
            val shortcut = shortcutId?.let { context.app.shortcuts.get(it) }
            if (shortcut == null) {
                views.setTextViewText(R.id.widget_label, "Tap app to set up")
                views.setImageViewResource(R.id.widget_icon, R.drawable.ic_notification)
                manager.updateAppWidget(widgetId, views)
                return
            }
            val running = RunService.running.value == shortcut.id
            views.setImageViewBitmap(R.id.widget_icon, ShortcutIcons.bitmap(shortcut, 144))
            views.setTextViewText(R.id.widget_label, if (running) "Running…" else shortcut.name)
            val pending = PendingIntent.getForegroundService(
                context, widgetId, RunService.intent(context, shortcut.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
