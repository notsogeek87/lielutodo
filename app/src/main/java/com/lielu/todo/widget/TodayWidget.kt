package com.lielu.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.lielu.todo.LieluApplication
import com.lielu.todo.MainActivity
import com.lielu.todo.QuickAddActivity
import com.lielu.todo.R
import com.lielu.todo.data.todo.productivity
import com.lielu.todo.ui.common.dueLabel
import java.time.LocalDate

/** Widget liste : tâches du jour et en retard, avec case à cocher et bouton d'ajout. */
class TodayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { updateTodayWidget(context, manager, it) }
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        WidgetConfigStore(context).remove(appWidgetIds)
    }
}

/** Dessine (ou redessine après un changement de configuration) un widget liste. */
fun updateTodayWidget(
    context: Context,
    manager: AppWidgetManager,
    id: Int,
) {
    val views = RemoteViews(context.packageName, R.layout.widget_today)
    val container = (context.applicationContext as LieluApplication).container
    val config = WidgetConfigStore(context).get(id)
    val projectTitle =
        if (config.projectId == PERSONAL_PROJECT) {
            "Tâches personnelles"
        } else {
            container.todoRepository.state.value.projects
                .firstOrNull { it.id == config.projectId }
                ?.title
        }
    views.setTextViewText(R.id.widget_title, projectTitle ?: config.period.title)
    views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, scaled(TITLE_SP, config))
    views.setTextViewTextSize(R.id.widget_empty, TypedValue.COMPLEX_UNIT_SP, scaled(EMPTY_SP, config))
    val dynamic = config.dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    views.setImageViewResource(
        R.id.widget_bg,
        if (dynamic) R.drawable.widget_background_dynamic else R.drawable.widget_background,
    )
    views.setInt(R.id.widget_bg, "setImageAlpha", config.opacityPercent * MAX_ALPHA / PERCENT)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        views.setColorStateList(
            R.id.widget_title,
            "setTextColor",
            if (dynamic) R.color.widget_dynamic_accent else R.color.widget_accent,
        )
        views.setColorStateList(
            R.id.widget_empty,
            "setTextColor",
            if (dynamic) R.color.widget_dynamic_secondary else R.color.widget_text_secondary,
        )
        views.setColorStateList(
            R.id.widget_divider,
            "setBackgroundTintList",
            if (dynamic) R.color.widget_dynamic_stroke else 0,
        )
    }
    val adapter =
        Intent(context, TodayWidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
    views.setRemoteAdapter(R.id.widget_list, adapter)
    views.setEmptyView(R.id.widget_list, R.id.widget_empty)
    views.setPendingIntentTemplate(
        R.id.widget_list,
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, WidgetActionActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        ),
    )
    val addAction =
        PendingIntent.getActivity(
            context,
            1,
            Intent(context, QuickAddActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    val addButtons =
        mapOf(
            WidgetAddSize.SMALL to R.id.widget_add_small,
            WidgetAddSize.MEDIUM to R.id.widget_add_medium,
            WidgetAddSize.LARGE to R.id.widget_add,
        )
    addButtons.forEach { (size, buttonId) ->
        views.setViewVisibility(buttonId, if (size == config.addSize) View.VISIBLE else View.GONE)
        views.setOnClickPendingIntent(buttonId, addAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(
                buttonId,
                "setBackgroundTintList",
                if (dynamic) R.color.widget_dynamic_button else 0,
            )
            views.setColorStateList(
                buttonId,
                "setImageTintList",
                if (dynamic) R.color.widget_dynamic_button_icon else 0,
            )
        }
    }
    views.setOnClickPendingIntent(
        R.id.widget_title,
        PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ),
    )
    manager.updateAppWidget(id, views)
    manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
}

private const val TITLE_SP = 16f
private const val EMPTY_SP = 14f
private const val ITEM_SP = 14f
private const val DUE_SP = 12f
private const val MAX_ALPHA = 255
private const val PERCENT = 100

private fun scaled(
    sp: Float,
    config: WidgetConfig,
): Float = sp * config.fontPercent / PERCENT

class TodayWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayWidgetFactory(
            applicationContext,
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID),
            intent.getBooleanExtra(EXTRA_FEATURED_FIRST, false),
        )

    companion object {
        const val EXTRA_FEATURED_FIRST = "featured_first"
    }
}

private class TodayWidgetFactory(
    private val context: Context,
    private val widgetId: Int,
    private val featuredFirst: Boolean,
) : RemoteViewsService.RemoteViewsFactory {
    // Remplacée d'un bloc (jamais modifiée) : le lanceur lit depuis un autre thread que celui qui recharge.
    @Volatile
    private var items = emptyList<com.lielu.todo.data.model.Task>()

    // Projets et boîte de réception lus avec la liste : le nom du projet s'affiche sous chaque tâche.
    @Volatile
    private var projects = emptyList<com.lielu.todo.data.model.Project>()

    @Volatile
    private var inboxId = 0L

    private fun config(): WidgetConfig =
        WidgetConfigStore(context).get(widgetId, if (featuredFirst) nextTaskWidgetDefaults else WidgetConfig())

    private fun load() {
        // En cas d'erreur on garde la liste précédente plutôt que d'afficher un widget vide.
        runCatching {
            val state =
                (context.applicationContext as LieluApplication)
                    .container.todoRepository.state.value
            projects = state.projects
            inboxId = state.inboxId
            val config = config()
            val tasks =
                widgetTasks(
                    state.tasks,
                    LocalDate.now(),
                    config,
                    state.projects,
                    state.inboxId,
                    state.userId,
                )
            val pinned = if (featuredFirst) tasks.firstOrNull { it.id == config.pinnedTaskId } else null
            items = if (pinned == null) tasks else listOf(pinned) + tasks.filterNot { it.id == pinned.id }
        }
    }

    override fun onCreate() = load()

    override fun onDataSetChanged() = load()

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount() = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val task = items.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_item)
        val config = config()
        if (featuredFirst && position == 0) return featuredTaskViews(context, task, config)
        val views = RemoteViews(context.packageName, R.layout.widget_item)
        views.setTextViewText(R.id.item_title, task.title)
        views.setTextViewTextSize(R.id.item_title, TypedValue.COMPLEX_UNIT_SP, scaled(ITEM_SP, config))
        views.setTextViewTextSize(R.id.item_due, TypedValue.COMPLEX_UNIT_SP, scaled(DUE_SP, config))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dynamic = config.dynamicColors
            val titleColor =
                when {
                    dynamic -> R.color.widget_dynamic_text
                    featuredFirst -> R.color.next_on_card
                    else -> R.color.widget_text
                }
            val dueColor =
                when {
                    dynamic -> R.color.widget_dynamic_secondary
                    featuredFirst -> R.color.next_on_card
                    else -> R.color.widget_text_secondary
                }
            views.setColorStateList(R.id.item_title, "setTextColor", titleColor)
            views.setColorStateList(R.id.item_due, "setTextColor", dueColor)
            views.setColorStateList(
                R.id.item_check,
                "setImageTintList",
                if (dynamic) R.color.widget_dynamic_secondary else 0,
            )
        } else if (featuredFirst) {
            val color = context.getColor(R.color.next_on_card)
            views.setTextColor(R.id.item_title, color)
            views.setTextColor(R.id.item_due, color)
        }
        val subtitle =
            widgetSubtitle(
                task.plannedAt?.let { dueLabel(it, LocalDate.now()) },
                widgetProjectLabel(task, projects, inboxId),
            )
        views.setTextViewText(R.id.item_due, subtitle)
        views.setViewVisibility(R.id.item_due, if (subtitle.isEmpty()) View.GONE else View.VISIBLE)
        views.setOnClickFillInIntent(R.id.item_check, widgetTaskIntent(task.id, complete = true))
        views.setOnClickFillInIntent(R.id.item_text, widgetTaskIntent(task.id, complete = false))
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount() = if (featuredFirst) 2 else 1

    override fun getItemId(position: Int) = items.getOrNull(position)?.id ?: position.toLong()

    override fun hasStableIds() = true
}

internal fun widgetTaskIntent(
    taskId: Long,
    complete: Boolean,
): Intent =
    Intent()
        .putExtra(WidgetActionActivity.EXTRA_TASK_ID, taskId)
        .putExtra(WidgetActionActivity.EXTRA_COMPLETE, complete)

/** Widget d'une seule ligne : ouvre l'ajout rapide. */
class QuickAddWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_quick_add)
            views.setOnClickPendingIntent(
                R.id.quick_add_root,
                PendingIntent.getActivity(
                    context,
                    3,
                    Intent(context, QuickAddActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            manager.updateAppWidget(id, views)
        }
    }
}

/** Demande aux widgets liste de se redessiner : appelé à chaque changement des tâches. */
fun refreshWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    // Réapplique l'adaptateur en entier (comme une reconfiguration) : un simple « données changées » est perdu
    // quand le lanceur a redémarré ou détaché la liste, et le widget restait vide jusqu'à une reconfiguration.
    manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java)).forEach {
        runCatching { updateTodayWidget(context, manager, it) }
    }
    manager.getAppWidgetIds(ComponentName(context, NextTaskWidgetProvider::class.java)).forEach {
        runCatching { updateNextTaskWidget(context, manager, it) }
    }
    manager.getAppWidgetIds(ComponentName(context, ProductivityWidgetProvider::class.java)).forEach {
        manager.updateAppWidget(it, productivityViews(context))
    }
}

/** Widget productivité : tâches terminées aujourd'hui et sur 7 jours, calculées sur le cache local. */
class ProductivityWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { manager.updateAppWidget(it, productivityViews(context)) }
    }
}

private fun productivityViews(context: Context): RemoteViews {
    val repository = (context.applicationContext as LieluApplication).container.todoRepository
    val stats = productivity(repository.state.value.tasks, LocalDate.now())
    val views = RemoteViews(context.packageName, R.layout.widget_productivity)
    views.setTextViewText(R.id.productivity_today, stats.today.toString())
    views.setTextViewText(R.id.productivity_week, "${stats.week} cette semaine · série de ${stats.streak} j")
    views.setOnClickPendingIntent(
        R.id.productivity_root,
        PendingIntent.getActivity(
            context,
            4,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ),
    )
    return views
}
