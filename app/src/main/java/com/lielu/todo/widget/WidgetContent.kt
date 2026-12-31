package com.lielu.todo.widget

import com.lielu.todo.data.model.Project
import com.lielu.todo.data.model.Task
import com.lielu.todo.ui.common.localDate
import java.time.LocalDate

/** Quelles tâches (selon leur échéance) le widget liste affiche. */
enum class WidgetPeriod(
    val label: String,
    val title: String,
) {
    OVERDUE_TODAY("Aujourd'hui et en retard", "Aujourd'hui"),
    TODAY("Aujourd'hui seulement", "Aujourd'hui"),
    WEEK("7 prochains jours (et en retard)", "7 jours"),
    DATED("Toutes celles qui ont une date", "Avec date"),
    ALL("Toutes, sans limite de date", "Toutes"),
}

enum class WidgetAddSize(
    val label: String,
) {
    SMALL("Petit"),
    MEDIUM("Moyen"),
    LARGE("Grand"),
}

/** Choix de l'utilisateur pour un widget liste. [projectId] 0 = tous les projets, [PERSONAL_PROJECT] = tâches personnelles. */
data class WidgetConfig(
    val period: WidgetPeriod = WidgetPeriod.OVERDUE_TODAY,
    val projectId: Long = 0,
    val includeSubProjects: Boolean = true,
    /** Taille du texte en % de la taille normale. */
    val fontPercent: Int = DEFAULT_FONT_PERCENT,
    /** Opacité du fond en % (0 = fond invisible). */
    val opacityPercent: Int = DEFAULT_OPACITY_PERCENT,
    val addSize: WidgetAddSize = WidgetAddSize.LARGE,
    val dynamicColors: Boolean = false,
    val pinnedTaskId: Long = 0,
    val frostedGlass: Boolean = false,
    val newestFirst: Boolean = false,
)

/** Valeur de [WidgetConfig.projectId] : boîte de réception + tâches affectées à l'utilisateur dans les autres projets. */
const val PERSONAL_PROJECT = -2L

const val DEFAULT_FONT_PERCENT = 100
const val DEFAULT_OPACITY_PERCENT = 100

private val byDeadline =
    compareBy<Task, java.time.Instant?>(nullsLast()) { it.dueDate }
        .thenByDescending { it.priority }
        .thenBy { it.position }
        .thenBy { it.id }

// Les tâches hors ligne ont des identifiants temporaires décroissants jusqu'à la synchronisation.
private val byCreation =
    compareByDescending<Task> { it.id < 0 }
        .thenByDescending { it.createdAt }
        .thenByDescending { if (it.id < 0) -it.id else it.id }

fun widgetTasks(
    tasks: List<Task>,
    today: LocalDate,
    config: WidgetConfig = WidgetConfig(),
    projects: List<Project> = emptyList(),
    inboxId: Long = 0,
    userId: Long = 0,
): List<Task> {
    val projectIds = projectScope(config, projects)
    val inScope = { t: Task ->
        when {
            config.projectId == PERSONAL_PROJECT -> t.projectId == inboxId || t.assignees.any { it.id == userId }
            else -> projectIds == null || t.projectId in projectIds
        }
    }
    return tasks
        .filter { it.parentId == 0L && !it.done && inScope(it) && matchesPeriod(it, today, config) }
        .sortedWith(if (config.newestFirst) byCreation else byDeadline)
}

/**
 * Projet affiché sous une tâche du widget : son nom, sauf pour une tâche personnelle (boîte de réception) ou un projet
 * inconnu du cache, où on n'affiche rien.
 */
fun widgetProjectLabel(
    task: Task,
    projects: List<Project>,
    inboxId: Long,
): String? {
    if (task.projectId == inboxId) return null
    return projects.firstOrNull { it.id == task.projectId }?.title?.takeIf { it.isNotBlank() }
}

/** 2e ligne d'une tâche du widget : « échéance · projet », sans séparateur orphelin. */
fun widgetSubtitle(
    due: String?,
    project: String?,
): String = listOfNotNull(due?.takeIf { it.isNotBlank() }, project).joinToString(" · ")

private fun matchesPeriod(
    task: Task,
    today: LocalDate,
    config: WidgetConfig,
): Boolean {
    val due = task.plannedAt?.localDate()
    return when (config.period) {
        WidgetPeriod.OVERDUE_TODAY -> due != null && !due.isAfter(today)
        WidgetPeriod.TODAY -> due == today
        WidgetPeriod.WEEK -> due != null && !due.isAfter(today.plusDays(WEEK_DAYS))
        WidgetPeriod.DATED -> due != null
        WidgetPeriod.ALL -> true
    }
}

/** Ids de projets visés (le projet choisi et ses sous-projets), `null` = tous. */
private fun projectScope(
    config: WidgetConfig,
    projects: List<Project>,
): Set<Long>? {
    if (config.projectId <= 0L) return null
    val ids = mutableSetOf(config.projectId)
    if (config.includeSubProjects) {
        var grew = true
        while (grew) {
            grew = projects.filter { it.parentId in ids }.any { ids.add(it.id) }
        }
    }
    return ids
}

private const val WEEK_DAYS = 6L
