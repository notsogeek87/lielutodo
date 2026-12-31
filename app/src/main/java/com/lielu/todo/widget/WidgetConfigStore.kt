package com.lielu.todo.widget

import android.content.Context

/** Configuration de chaque widget liste (par id de widget), propre à l'appareil donc hors sauvegarde. */
class WidgetConfigStore(
    private val context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences("widget_config", Context.MODE_PRIVATE)

    fun get(
        widgetId: Int,
        defaults: WidgetConfig = WidgetConfig(),
    ): WidgetConfig =
        WidgetConfig(
            newestFirst = prefs.getBoolean("newest_$widgetId", false),
            period =
                WidgetPeriod.entries.firstOrNull { it.name == prefs.getString("period_$widgetId", null) }
                    ?: defaults.period,
            projectId = prefs.getLong("project_$widgetId", 0),
            includeSubProjects = prefs.getBoolean("sub_$widgetId", true),
            fontPercent = prefs.getInt("font_$widgetId", defaults.fontPercent),
            opacityPercent =
                prefs
                    .getInt(
                        "opacity_$widgetId",
                        defaults.opacityPercent,
                    ).coerceIn(0, 100),
            addSize =
                WidgetAddSize.entries.firstOrNull { it.name == prefs.getString("add_size_$widgetId", null) }
                    ?: defaults.addSize,
            dynamicColors = prefs.getBoolean("dynamic_colors_$widgetId", defaults.dynamicColors),
            pinnedTaskId = prefs.getLong("pinned_task_$widgetId", 0),
            frostedGlass = prefs.getBoolean("frosted_glass_$widgetId", false),
        )

    fun set(
        widgetId: Int,
        config: WidgetConfig,
    ) {
        prefs
            .edit()
            .putBoolean("newest_$widgetId", config.newestFirst)
            .putString("period_$widgetId", config.period.name)
            .putLong("project_$widgetId", config.projectId)
            .putBoolean("sub_$widgetId", config.includeSubProjects)
            .putInt("font_$widgetId", config.fontPercent)
            .putInt("opacity_$widgetId", config.opacityPercent)
            .putString("add_size_$widgetId", config.addSize.name)
            .putBoolean("dynamic_colors_$widgetId", config.dynamicColors)
            .putLong("pinned_task_$widgetId", config.pinnedTaskId)
            .putBoolean("frosted_glass_$widgetId", config.frostedGlass)
            .apply()
    }

    fun remove(widgetIds: IntArray) {
        val editor = prefs.edit()
        widgetIds.forEach {
            editor
                .remove("newest_$it")
                .remove("period_$it")
                .remove("project_$it")
                .remove("sub_$it")
                .remove("font_$it")
                .remove("opacity_$it")
                .remove("add_size_$it")
                .remove("dynamic_colors_$it")
                .remove("pinned_task_$it")
                .remove("frosted_glass_$it")
            widgetGlassFile(context, it).delete()
        }
        editor.apply()
    }
}
