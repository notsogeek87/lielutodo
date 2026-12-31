package com.lielu.todo.todo

import com.lielu.todo.data.model.Project
import com.lielu.todo.data.model.Reminder
import com.lielu.todo.data.model.User
import com.lielu.todo.data.model.taskFromJson
import com.lielu.todo.reminder.planReminders
import com.lielu.todo.widget.PERSONAL_PROJECT
import com.lielu.todo.widget.WidgetConfig
import com.lielu.todo.widget.WidgetPeriod
import com.lielu.todo.widget.widgetProjectLabel
import com.lielu.todo.widget.widgetSubtitle
import com.lielu.todo.widget.widgetTasks
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ReminderPlanTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-10-25T08:00:00Z")

    private fun task(
        id: Int,
        due: String?,
        done: Boolean = false,
        reminders: List<Reminder> = emptyList(),
    ) = taskFromJson(
        JSONObject()
            .put("id", id)
            .put("title", "T$id")
            .put("project_id", 1)
            .put("done", done)
            .put("due_date", due ?: "0001-01-01T00:00:00Z"),
    ).copy(reminders = reminders)

    @Test
    fun dueTimeNotifiesOnlyWhenTheTaskHasATimeOfDay() {
        val timed = task(1, "2026-10-25T09:30:00Z")
        val dateOnly = task(2, "2026-10-25T12:00:00Z")
        val plan = planReminders(listOf(timed, dateOnly), now, zone)
        assertEquals(listOf(1L), plan.map { it.taskId })
        assertEquals(Instant.parse("2026-10-25T09:30:00Z"), plan.single().at)
    }

    @Test
    fun tasksAssignedOnlyToSomeoneElseDoNotRing() {
        val me = User(7, "moi", "")
        val other = User(8, "autre", "")
        val due = "2026-10-25T09:30:00Z"
        val tasks =
            listOf(
                task(1, due),
                task(2, due).copy(assignees = listOf(me)),
                task(3, due).copy(assignees = listOf(other)),
                task(4, due).copy(assignees = listOf(other, me)),
            )
        assertEquals(listOf(1L, 2L, 4L), planReminders(tasks, now, zone, userId = 7).map { it.taskId })
        // Utilisateur encore inconnu (cache sans user_id) : rien n'est écarté.
        assertEquals(listOf(1L, 2L, 3L, 4L), planReminders(tasks, now, zone).map { it.taskId })
    }

    @Test
    fun explicitRemindersReplaceTheDueTimeAndFollowTheDueDate() {
        val t =
            task(
                1,
                "2026-10-25T18:00:00Z",
                reminders = listOf(Reminder.beforeDue(3_600), Reminder(Instant.parse("2026-10-26T07:00:00Z"))),
            )
        val plan = planReminders(listOf(t), now, zone)
        assertEquals(listOf("2026-10-25T17:00:00Z", "2026-10-26T07:00:00Z").map(Instant::parse), plan.map { it.at })
    }

    @Test
    fun doneTasksAndPastRemindersAreSkippedAndThePlanIsSortedAndCapped() {
        val tasks =
            listOf(
                task(1, "2026-10-25T07:00:00Z"),
                task(2, "2026-10-25T10:00:00Z", done = true),
                task(3, "2026-10-26T10:00:00Z"),
                task(4, "2026-10-25T09:00:00Z"),
            )
        val plan = planReminders(tasks, now, zone, max = 2)
        assertEquals(listOf(4L, 3L), plan.map { it.taskId })
        assertTrue(plan.zipWithNext().all { (a, b) -> !a.at.isAfter(b.at) })
    }

    @Test
    fun widgetSortsByDeadlineOrNewestIncludingOfflineTasks() {
        val today = LocalDate.of(2026, 10, 25)
        val tasks =
            listOf(
                task(1, "2026-10-25T12:00:00Z").copy(createdAt = now),
                task(2, "2026-10-24T12:00:00Z").copy(createdAt = now.minusSeconds(30)),
                task(-1, null),
                task(-2, null),
                task(3, null, done = true),
            )
        val config = WidgetConfig(WidgetPeriod.ALL)
        val recent = config.copy(newestFirst = true)
        assertEquals(listOf(2L, 1L, -2L, -1L), widgetTasks(tasks, today, config).map { it.id })
        assertEquals(listOf(-2L, -1L, 1L, 2L), widgetTasks(tasks, today, recent).map { it.id })
    }

    @Test
    fun widgetShowsOverdueAndTodayOnly() {
        val today = LocalDate.of(2026, 10, 25)
        val tasks =
            listOf(
                task(1, "2026-10-24T12:00:00Z"),
                task(2, "2026-10-25T12:00:00Z"),
                task(3, "2026-10-26T12:00:00Z"),
                task(4, null),
                task(5, "2026-10-25T12:00:00Z", done = true),
            )
        assertEquals(listOf(1L, 2L), widgetTasks(tasks, today).map { it.id })
    }

    @Test
    fun widgetConfigChoosesPeriodAndProject() {
        val today = LocalDate.of(2026, 10, 25)
        val tasks =
            listOf(
                task(1, "2026-10-24T12:00:00Z"),
                task(2, "2026-10-25T12:00:00Z"),
                task(3, "2026-10-28T12:00:00Z"),
                task(4, "2026-12-01T12:00:00Z"),
                task(5, null),
            )

        fun ids(period: WidgetPeriod) = widgetTasks(tasks, today, WidgetConfig(period)).map { it.id }
        assertEquals(listOf(2L), ids(WidgetPeriod.TODAY))
        assertEquals(listOf(1L, 2L, 3L), ids(WidgetPeriod.WEEK))
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(WidgetPeriod.DATED))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), ids(WidgetPeriod.ALL))
        assertEquals(
            emptyList<Long>(),
            widgetTasks(tasks, today, WidgetConfig(WidgetPeriod.ALL, projectId = 9)).map { it.id },
        )
    }

    @Test
    fun widgetPersonalMixesInboxAndAssignedTasks() {
        val today = LocalDate.of(2026, 10, 25)
        val me = User(5, "moi", "Moi")
        val tasks =
            listOf(
                task(1, null).copy(projectId = 1),
                task(2, null).copy(projectId = 2, assignees = listOf(me)),
                task(3, null).copy(projectId = 2),
            )
        val config = WidgetConfig(WidgetPeriod.ALL, projectId = PERSONAL_PROJECT)
        assertEquals(listOf(1L, 2L), widgetTasks(tasks, today, config, inboxId = 1, userId = 5).map { it.id })
    }

    @Test
    fun leWidgetAfficheLeProjetSaufPourUneTachePersonnelle() {
        val projects =
            listOf(
                Project(1, "Boîte de réception", 0, "", false, false, 1.0),
                Project(2, "Travail", 0, "", false, false, 2.0),
            )
        val perso = task(1, null)
        val travail = task(2, null).copy(projectId = 2)
        val inconnu = task(3, null).copy(projectId = 99)

        assertEquals(null, widgetProjectLabel(perso, projects, inboxId = 1))
        assertEquals("Travail", widgetProjectLabel(travail, projects, inboxId = 1))
        assertEquals(null, widgetProjectLabel(inconnu, projects, inboxId = 1))
        assertEquals("Aujourd'hui · Travail", widgetSubtitle("Aujourd'hui", "Travail"))
        assertEquals("Travail", widgetSubtitle(null, "Travail"))
        assertEquals("Aujourd'hui", widgetSubtitle("Aujourd'hui", null))
        assertEquals("", widgetSubtitle(null, null))
    }
}
