package com.lielu.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.lielu.todo.R

class WidgetSortReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(context)
        val provider = manager.getAppWidgetInfo(id)?.provider ?: return
        val next = provider.className == NextTaskWidgetProvider::class.java.name
        val store = WidgetConfigStore(context)
        val config = store.get(id, if (next) nextTaskWidgetDefaults else WidgetConfig())
        store.set(id, config.copy(newestFirst = !config.newestFirst))
        if (next) updateNextTaskWidget(context, manager, id) else updateTodayWidget(context, manager, id)
    }
}

internal fun RemoteViews.bindSort(
    context: Context,
    id: Int,
    config: WidgetConfig,
) {
    val intent =
        Intent(context, WidgetSortReceiver::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    val label = if (config.newestFirst) R.string.sort_created else R.string.sort_due
    val hint = if (config.newestFirst) R.string.switch_to_due else R.string.switch_to_created
    setTextViewText(R.id.widget_sort, context.getString(label))
    setContentDescription(R.id.widget_sort, context.getString(hint))
    setOnClickPendingIntent(
        R.id.widget_sort,
        PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE),
    )
}
