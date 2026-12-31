package com.lielu.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.lielu.todo.MainActivity
import com.lielu.todo.QuickAddActivity
import com.lielu.todo.R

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
        updateNextTaskWidget(context, manager, appWidgetId)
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
) {
    val config = WidgetConfigStore(context).get(id, nextTaskWidgetDefaults)
    val views = RemoteViews(context.packageName, R.layout.widget_next)
    views.bindSort(context, id, config)
    val adapter =
        Intent(context, TodayWidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            putExtra(TodayWidgetService.EXTRA_FEATURED_FIRST, true)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
    views.setRemoteAdapter(R.id.next_list, adapter)
    views.setEmptyView(R.id.next_list, R.id.next_empty)
    views.setPendingIntentTemplate(
        R.id.next_list,
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, WidgetActionActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        ),
    )
    views.setOnClickPendingIntent(
        R.id.next_heading,
        PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )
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
        val primary = if (dynamic) R.color.next_dynamic_action else 0
        val onPrimary = if (dynamic) R.color.next_dynamic_on_action else R.color.next_on_action
        val onCaption =
            when {
                config.frostedGlass -> android.R.color.white
                dynamic -> R.color.widget_dynamic_text
                else -> R.color.next_on_card
            }
        views.setColorStateList(R.id.widget_sort, "setTextColor", onCaption)
        views.setColorStateList(R.id.next_heading, "setTextColor", onCaption)
        views.setColorStateList(R.id.next_empty, "setTextColor", onCaption)
        addButtons.forEach { button ->
            views.setColorStateList(button, "setBackgroundTintList", primary)
            views.setColorStateList(button, "setTextColor", onPrimary)
        }
    } else {
        val captionColor = if (config.frostedGlass) Color.WHITE else context.getColor(R.color.next_on_card)
        views.setTextColor(R.id.widget_sort, captionColor)
        views.setTextColor(R.id.next_heading, captionColor)
        views.setTextColor(R.id.next_empty, captionColor)
    }
    val glass = if (config.frostedGlass) readWidgetGlass(context, id, manager.getAppWidgetOptions(id)) else null
    views.setImageViewBitmap(R.id.next_glass, glass)
    if (config.frostedGlass) {
        views.setImageViewResource(
            R.id.next_bg,
            if (glass == null) R.drawable.next_widget_frosted_fallback else R.drawable.next_widget_frosted_border,
        )
        views.setInt(R.id.next_bg, "setImageAlpha", 255)
    } else {
        val background =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.dynamicColors) {
                R.drawable.next_widget_glass_dynamic
            } else {
                R.drawable.next_widget_background
            }
        views.setImageViewResource(R.id.next_bg, background)
        views.setInt(R.id.next_bg, "setImageAlpha", config.opacityPercent * 255 / 100)
    }
    manager.updateAppWidget(id, views)
    manager.notifyAppWidgetViewDataChanged(id, R.id.next_list)
}

internal fun nextTaskViews(
    context: Context,
    taskId: Long,
    title: String,
    subtitle: String,
    config: WidgetConfig,
    featured: Boolean,
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_next_featured)
    val titleSize = if (featured) 16f else 15f
    val highlight = if (featured) View.VISIBLE else View.GONE
    views.setViewVisibility(R.id.next_row_tint, highlight)
    views.setViewVisibility(R.id.next_row_marker, highlight)
    views.setTextViewText(R.id.next_title, title)
    views.setTextViewText(R.id.next_due, subtitle)
    views.setViewVisibility(R.id.next_due, if (subtitle.isEmpty()) View.GONE else View.VISIBLE)
    views.setTextViewTextSize(R.id.next_title, TypedValue.COMPLEX_UNIT_SP, titleSize * config.fontPercent / 100)
    views.setOnClickFillInIntent(R.id.next_task, widgetTaskIntent(taskId, complete = false))
    views.setOnClickFillInIntent(R.id.next_complete, widgetTaskIntent(taskId, complete = true))
    val frosted = config.frostedGlass
    views.setInt(R.id.next_row_tint, "setImageAlpha", if (frosted) 160 else 255)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = config.dynamicColors
        val card =
            when {
                frosted -> R.color.next_frosted_card
                dynamic -> R.color.next_dynamic_card
                else -> 0
            }
        val accent = if (dynamic) R.color.next_dynamic_action else R.color.next_action
        val onCard =
            when {
                frosted -> android.R.color.white
                dynamic && featured -> R.color.next_dynamic_on_card
                dynamic -> R.color.widget_dynamic_text
                else -> R.color.next_on_card
            }
        views.setColorStateList(R.id.next_row_tint, "setImageTintList", card)
        views.setColorStateList(
            R.id.next_row_marker,
            "setImageTintList",
            if (frosted) R.color.next_frosted_marker else accent,
        )
        views.setColorStateList(R.id.next_complete, "setImageTintList", if (frosted) android.R.color.white else accent)
        views.setColorStateList(R.id.next_title, "setTextColor", onCard)
        views.setColorStateList(R.id.next_due, "setTextColor", onCard)
    } else {
        val onCard = if (frosted) Color.WHITE else context.getColor(R.color.next_on_card)
        val accent = context.getColor(R.color.next_action)
        val card = context.getColor(if (frosted) R.color.next_frosted_card else R.color.next_card)
        val marker = if (frosted) context.getColor(R.color.next_frosted_marker) else accent
        views.setTextColor(R.id.next_title, onCard)
        views.setTextColor(R.id.next_due, onCard)
        views.setInt(R.id.next_complete, "setColorFilter", if (frosted) Color.WHITE else accent)
        views.setInt(R.id.next_row_marker, "setColorFilter", marker)
        views.setInt(R.id.next_row_tint, "setColorFilter", card)
    }
    return views
}
