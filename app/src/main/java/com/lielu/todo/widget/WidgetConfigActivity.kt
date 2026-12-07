package com.lielu.todo.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lielu.todo.LieluApplication
import com.lielu.todo.R
import com.lielu.todo.data.model.Project
import com.lielu.todo.data.model.Task
import com.lielu.todo.ui.theme.ThemedContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Configuration d'un widget liste, ouverte à son ajout (et par appui long > « Reconfigurer ») : l'utilisateur choisit
 * la période des tâches affichées (jusqu'à « sans limite ») et le projet (ou tous).
 */
open class WidgetConfigActivity : ComponentActivity() {
    protected open val nextTask = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId =
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Si l'utilisateur quitte sans valider, Android n'ajoute pas le widget.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val container = (application as LieluApplication).container
        val store = WidgetConfigStore(this)
        setContent {
            ThemedContent(container.settingsRepository) {
                val state by container.todoRepository.state.collectAsStateWithLifecycle()
                val defaults = if (nextTask) nextTaskWidgetDefaults else WidgetConfig()
                var config by remember { mutableStateOf(store.get(widgetId, defaults)) }
                var glassImage by rememberSaveable { mutableStateOf<Uri?>(null) }
                var imageError by rememberSaveable { mutableStateOf(false) }
                var saving by remember { mutableStateOf(false) }
                val chooseImage =
                    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                        if (uri != null) {
                            glassImage = uri
                            imageError = false
                        }
                    }
                val hasSavedImage = remember { widgetGlassFile(this, widgetId).baseFile.isFile }
                val pinnableTasks =
                    if (nextTask) {
                        widgetTasks(state.tasks, LocalDate.now(), config, state.projects, state.inboxId, state.userId)
                    } else {
                        emptyList()
                    }
                WidgetConfigScreen(
                    config = config,
                    projects = state.projects.filter { !it.isArchived }.sortedBy { it.title.lowercase() },
                    inboxId = state.inboxId,
                    pinnableTasks = pinnableTasks.takeIf { nextTask },
                    onChange = { config = it },
                    onChooseImage = { chooseImage.launch("image/*") },
                    imageSelected = glassImage != null || hasSavedImage,
                    imageError = imageError,
                    saving = saving,
                    onSave = {
                        val selectedConfig = config
                        val selectedImage = glassImage
                        saving = true
                        lifecycleScope.launch {
                            try {
                                if (selectedConfig.frostedGlass && selectedImage != null) {
                                    withContext(Dispatchers.IO) {
                                        saveWidgetGlass(this@WidgetConfigActivity, widgetId, selectedImage)
                                    }
                                }
                                store.set(widgetId, selectedConfig)
                                val manager = AppWidgetManager.getInstance(this@WidgetConfigActivity)
                                if (nextTask) {
                                    updateNextTaskWidget(this@WidgetConfigActivity, manager, widgetId)
                                } else {
                                    updateTodayWidget(this@WidgetConfigActivity, manager, widgetId)
                                }
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                                finish()
                            } catch (_: IOException) {
                                imageError = true
                            } catch (_: SecurityException) {
                                imageError = true
                            } finally {
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }
}

class NextTaskWidgetConfigActivity : WidgetConfigActivity() {
    override val nextTask = true
}

@androidx.compose.runtime.Composable
private fun WidgetConfigScreen(
    config: WidgetConfig,
    projects: List<Project>,
    inboxId: Long,
    pinnableTasks: List<Task>?,
    onChange: (WidgetConfig) -> Unit,
    onChooseImage: () -> Unit,
    imageSelected: Boolean,
    imageError: Boolean,
    saving: Boolean,
    onSave: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!config.frostedGlass) {
                Text(
                    if (pinnableTasks == null) "Configurer le widget" else stringResource(R.string.widget_next_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    "Tâches affichées",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
                WidgetPeriod.entries.forEach { period ->
                    ChoiceRow(period.label, config.period == period) { onChange(config.copy(period = period)) }
                }
                Text("Projet", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
                ChoiceRow("Tâches personnelles", config.projectId == PERSONAL_PROJECT) {
                    onChange(config.copy(projectId = PERSONAL_PROJECT))
                }
                ChoiceRow("Tous les projets", config.projectId == 0L) { onChange(config.copy(projectId = 0)) }
                projects.filter { it.id != inboxId }.forEach { project ->
                    ChoiceRow(
                        project.title,
                        config.projectId == project.id,
                    ) { onChange(config.copy(projectId = project.id)) }
                }
            }
            if (pinnableTasks != null) {
                PinnedTaskPicker(pinnableTasks, config.pinnedTaskId) { onChange(config.copy(pinnedTaskId = it)) }
            }
            Text(
                "Taille du texte : ${config.fontPercent} %",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
            Slider(
                value = config.fontPercent.toFloat(),
                onValueChange = { onChange(config.copy(fontPercent = it.roundToInt())) },
                valueRange = 70f..160f,
            )
            Text(
                if (pinnableTasks == null) {
                    "Opacité du fond : ${config.opacityPercent} %"
                } else {
                    "Transparence du verre : ${100 - config.opacityPercent} %"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            Slider(
                value = if (pinnableTasks == null) config.opacityPercent.toFloat() else 100f - config.opacityPercent,
                onValueChange = {
                    val opacity = if (pinnableTasks == null) it.roundToInt() else 100 - it.roundToInt()
                    onChange(config.copy(opacityPercent = opacity))
                },
                valueRange = 0f..100f,
            )
            if (pinnableTasks != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Verre dépoli", modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.frostedGlass,
                        onCheckedChange = { onChange(config.copy(frostedGlass = it)) },
                        enabled = !saving,
                    )
                }
                if (config.frostedGlass) {
                    Text(
                        "Choisis une image recadrée sur la partie du fond d’écran derrière le widget.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onChooseImage, enabled = !saving) {
                        Text(if (imageSelected) "Changer l’image" else "Choisir une image")
                    }
                    if (imageError) {
                        Text(
                            "Impossible de lire l’image. Choisis-la à nouveau.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Text(
                "Taille du bouton +",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            WidgetAddSize.entries.forEach { size ->
                ChoiceRow(size.label, config.addSize == size) { onChange(config.copy(addSize = size)) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Couleurs adaptatives Android", modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.dynamicColors,
                        onCheckedChange = { onChange(config.copy(dynamicColors = it)) },
                    )
                }
            }
            if (pinnableTasks != null && (!config.dynamicColors || Build.VERSION.SDK_INT < Build.VERSION_CODES.S)) {
                Text("Accent fixe · Terracotta", style = MaterialTheme.typography.bodyMedium)
            }
            if (config.projectId > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Inclure les sous-projets", modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.includeSubProjects,
                        onCheckedChange = { onChange(config.copy(includeSubProjects = it)) },
                    )
                }
            }
            Button(
                onClick = onSave,
                enabled = !saving && (!config.frostedGlass || imageSelected),
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            ) { Text("Valider") }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@androidx.compose.runtime.Composable
private fun PinnedTaskPicker(
    tasks: List<Task>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedTitle = tasks.firstOrNull { it.id == selectedId }?.title ?: "Aucune"
    Button(onClick = { expanded = !expanded }, modifier = Modifier.padding(top = 8.dp)) {
        Text("Tâche épinglée : $selectedTitle")
    }
    if (expanded) {
        ChoiceRow("Aucune", selectedId == 0L) {
            onSelect(0)
            expanded = false
        }
        tasks.forEach { task ->
            ChoiceRow(task.title, selectedId == task.id) {
                onSelect(task.id)
                expanded = false
            }
        }
    }
}
