package com.lielu.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.lielu.todo.LieluApplication
import com.lielu.todo.QuickAddActivity
import com.lielu.todo.R
import com.lielu.todo.ui.common.dueLabel
import java.time.LocalDate

internal val nextTaskWidgetDefaults =
    WidgetConfig(period = WidgetPeriod.ALL, opacityPercent = 94, addSize = WidgetAddSize.MEDIUM, dynamicColors = true)

class NextTaskWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { updateNextTaskWidget(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateNextTaskWidget(context, manager, appWidgetId, newOptions)
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        WidgetConfigStore(context).remove(appWidgetIds)
    }
}

internal fun updateNextTaskWidget(
    context: Context,
    manager: AppWidgetManager,
    id: Int,
    options: Bundle = manager.getAppWidgetOptions(id),
) {
    val config = WidgetConfigStore(context).get(id, nextTaskWidgetDefaults)
    val app = context.applicationContext as LieluApplication
    val state = app.container.todoRepository.state.value
    val today = LocalDate.now()
    val tasks = widgetTasks(state.tasks, today, config, state.projects, state.inboxId, state.userId)
    val current = tasks.firstOrNull { it.id == config.pinnedTaskId } ?: tasks.firstOrNull()
    val next = tasks.firstOrNull { it.id != current?.id }
    val views = RemoteViews(context.packageName, R.layout.widget_next)
    val showNext =
        next != null &&
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= PREVIEW_MIN_WIDTH &&
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) >= PREVIEW_MIN_HEIGHT
    views.setTextViewText(R.id.next_title, current?.title ?: context.getString(R.string.widget_next_empty))
    views.setTextViewText(R.id.next_due, current?.plannedAt?.let { dueLabel(it, today) })
    views.setTextViewText(R.id.next_preview, next?.let { context.getString(R.string.widget_next_preview, it.title) })
    views.setViewVisibility(R.id.next_due, if (current?.plannedAt == null) View.GONE else View.VISIBLE)
    views.setViewVisibility(R.id.next_complete, if (current == null) View.GONE else View.VISIBLE)
    views.setViewVisibility(R.id.next_preview, if (showNext) View.VISIBLE else View.GONE)
    views.setTextViewTextSize(R.id.next_title, TypedValue.COMPLEX_UNIT_SP, 20f * config.fontPercent / 100)

    if (current != null) {
        views.setOnClickPendingIntent(R.id.next_task, taskAction(context, current.id, complete = false))
        views.setOnClickPendingIntent(R.id.next_complete, taskAction(context, current.id, complete = true))
    } else {
        views.setOnClickPendingIntent(R.id.next_task, null)
        views.setOnClickPendingIntent(R.id.next_complete, null)
    }
    val addAction =
        PendingIntent.getActivity(
            context,
            1,
            Intent(context, QuickAddActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val addButtons = listOf(R.id.next_add_small, R.id.next_add_medium, R.id.next_add_large)
    addButtons.forEachIndexed { index, button ->
        views.setViewVisibility(button, if (index == config.addSize.ordinal) View.VISIBLE else View.GONE)
        views.setOnClickPendingIntent(button, addAction)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = config.dynamicColors
        val background = if (dynamic) R.drawable.widget_background_dynamic else R.drawable.next_widget_background
        views.setImageViewResource(R.id.next_bg, background)
        views.setInt(R.id.next_bg, "setImageAlpha", config.opacityPercent * 255 / 100)
        val card = if (dynamic) R.color.next_dynamic_card else 0
        val primary = if (dynamic) R.color.next_dynamic_action else 0
        val onPrimary = if (dynamic) R.color.next_dynamic_on_action else R.color.next_on_action
        val onCard = if (dynamic) R.color.next_dynamic_on_card else R.color.next_on_card
        views.setColorStateList(R.id.next_task, "setBackgroundTintList", card)
        views.setColorStateList(R.id.next_complete, "setBackgroundTintList", primary)
        views.setColorStateList(R.id.next_complete, "setTextColor", onPrimary)
        views.setColorStateList(R.id.next_title, "setTextColor", onCard)
        views.setColorStateList(R.id.next_due, "setTextColor", onCard)
        val caption = if (dynamic) R.color.widget_dynamic_background else 0
        val onCaption = if (dynamic) R.color.widget_dynamic_text else R.color.next_on_card
        views.setColorStateList(R.id.next_heading, "setBackgroundTintList", caption)
        views.setColorStateList(R.id.next_heading, "setTextColor", onCaption)
        views.setColorStateList(R.id.next_preview, "setBackgroundTintList", caption)
        views.setColorStateList(R.id.next_preview, "setTextColor", onCaption)
        addButtons.forEach { button ->
            views.setColorStateList(button, "setBackgroundTintList", primary)
            views.setColorStateList(button, "setTextColor", onPrimary)
        }
    }
    views.setInt(R.id.next_bg, "setImageAlpha", config.opacityPercent * 255 / 100)
    manager.updateAppWidget(id, views)
}

private fun taskAction(
    context: Context,
    taskId: Long,
    complete: Boolean,
): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, WidgetActionActivity::class.java)
            .setData(Uri.parse("lielutodo://widget/next/$taskId/$complete"))
            .putExtra(WidgetActionActivity.EXTRA_TASK_ID, taskId)
            .putExtra(WidgetActionActivity.EXTRA_COMPLETE, complete),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

private const val PREVIEW_MIN_WIDTH = 250
private const val PREVIEW_MIN_HEIGHT = 154
