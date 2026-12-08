package com.kiwilist.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.kiwilist.MainActivity
import com.kiwilist.R
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.kiwilist.data.Category
import com.kiwilist.data.groupByCategory
import com.kiwilist.data.DeadlineFormat
import com.kiwilist.data.Task
import com.kiwilist.data.TaskRepository
import com.kiwilist.data.isOverdue
import com.kiwilist.data.isUrgent
import com.kiwilist.data.displayOrder

class KiwiWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = TaskRepository.get(context)
        repository.ensureLoaded()
        WidgetRefresher.scheduleNext(context)

        provideContent {
            val tasks by repository.tasks.collectAsState()
            val alertHours by repository.alertHours.collectAsState()
            val categories by repository.categories.collectAsState()
            val byCategory by repository.widgetByCategory.collectAsState()
            GlanceTheme {
                val now = System.currentTimeMillis()
                WidgetContent(tasks.displayOrder(now, alertHours), categories, byCategory, alertHours, now)
            }
        }
    }
}

class KiwiWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KiwiWidget()
}

/** Chamado quando a caixinha de uma tarefa é marcada no widget. */
class CompleteTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TaskIdKey] ?: return
        TaskRepository.get(context).setDone(id, true)
    }

    companion object {
        val TaskIdKey = ActionParameters.Key<Long>("taskId")
    }
}

/** Botão do topo do widget: alterna entre "Todas" e "Por categoria". */
class ToggleViewAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        TaskRepository.get(context).toggleWidgetView()
    }
}

private val OpenAddKey = ActionParameters.Key<Boolean>(MainActivity.EXTRA_OPEN_ADD)

/** Linha do widget: cabeçalho de bloco (só na visão por categoria) ou tarefa. */
private sealed interface WidgetRow { val id: Long }

private data class WidgetHeader(
    override val id: Long,
    val title: String,
    val count: Int,
    /** null = usa a cor de erro (Urgentes) ou cinza (Sem categoria). */
    val color: Color?,
    val urgent: Boolean,
) : WidgetRow

private data class WidgetTask(val task: Task, val urgent: Boolean, val category: Category?) : WidgetRow {
    override val id: Long get() = task.id
}

private fun widgetRows(
    tasks: List<Task>,
    categories: List<Category>,
    byCategory: Boolean,
    alertHours: Int,
    now: Long,
): List<WidgetRow> {
    val isUrgent = { t: Task -> t.isUrgent(now, alertHours) }
    val byId = categories.associateBy { it.id }
    if (!byCategory) return tasks.map { WidgetTask(it, isUrgent(it), it.categoryId?.let(byId::get)) }

    val (urgent, groups) = groupByCategory(tasks, categories, isUrgent)
    // Cabeçalhos usam ids negativos para não colidir com os das tarefas.
    var headerId = -1L
    return buildList {
        if (urgent.isNotEmpty()) {
            add(WidgetHeader(headerId--, "Urgentes", urgent.size, null, urgent = true))
            urgent.forEach { add(WidgetTask(it, true, it.categoryId?.let(byId::get))) }
        }
        groups.forEach { g ->
            add(
                WidgetHeader(
                    headerId--, g.category?.name ?: "Sem categoria", g.tasks.size,
                    g.category?.let { parseColor(it.color) }, urgent = false,
                ),
            )
            g.tasks.forEach { add(WidgetTask(it, false, null)) }
        }
    }
}

private fun parseColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)

@Composable
private fun WidgetContent(
    tasks: List<Task>,
    categories: List<Category>,
    byCategory: Boolean,
    alertHours: Int,
    now: Long,
) {
    val urgentCount = tasks.count { it.isUrgent(now, alertHours) }
    val rows = widgetRows(tasks, categories, byCategory, alertHours, now)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Cabeçalho: título (abre o app), contador e botão "+"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp),
        ) {
            Column(
                modifier = GlanceModifier.defaultWeight()
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                Text(
                    "KiwiList",
                    style = TextStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = GlanceTheme.colors.onSurface,
                    ),
                )
                Row {
                    Text(
                        if (tasks.size == 1) "1 pendente" else "${tasks.size} pendentes",
                        style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant),
                    )
                    if (urgentCount > 0) {
                        Text(
                            " · $urgentCount urgente${if (urgentCount > 1) "s" else ""}",
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = GlanceTheme.colors.error,
                            ),
                        )
                    }
                }
            }
            // Troca de visão: mostra a visão atual; tocar alterna.
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier
                    .height(32.dp)
                    .cornerRadius(16.dp)
                    .background(GlanceTheme.colors.secondaryContainer)
                    .padding(horizontal = 10.dp)
                    .clickable(actionRunCallback<ToggleViewAction>()),
            ) {
                Text(
                    if (byCategory) "Categorias" else "Todas",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = GlanceTheme.colors.onSecondaryContainer,
                    ),
                )
            }
            Spacer(GlanceModifier.size(8.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier
                    .size(36.dp)
                    .cornerRadius(18.dp)
                    .background(GlanceTheme.colors.primaryContainer)
                    .clickable(actionStartActivity<MainActivity>(actionParametersOf(OpenAddKey to true))),
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_add),
                    contentDescription = "Nova tarefa",
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                    modifier = GlanceModifier.size(20.dp),
                )
            }
        }

        if (tasks.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
            ) {
                Text(
                    "Tudo feito! 🥝",
                    style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurfaceVariant),
                )
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                items(rows, itemId = { it.id }) { row ->
                    when (row) {
                        is WidgetHeader -> WidgetHeaderRow(row)
                        is WidgetTask -> WidgetTaskRow(row.task, row.urgent, row.category, now)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorDot(color: ColorProvider, size: Int) {
    Box(
        modifier = GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(color),
    ) {}
}

@Composable
private fun WidgetHeaderRow(header: WidgetHeader) {
    val colors = GlanceTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = GlanceModifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp, bottom = 4.dp),
    ) {
        ColorDot(
            when {
                header.color != null -> ColorProvider(header.color)
                header.urgent -> colors.error
                else -> colors.outline
            },
            10,
        )
        Spacer(GlanceModifier.size(6.dp))
        Text(
            "${header.title}  ${header.count}",
            maxLines = 1,
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (header.urgent) colors.error else colors.onSurfaceVariant,
            ),
        )
    }
}

@Composable
private fun WidgetTaskRow(task: Task, urgent: Boolean, category: Category?, now: Long) {
    val colors = GlanceTheme.colors
    val background = if (urgent) colors.errorContainer else colors.surface
    val textColor = if (urgent) colors.onErrorContainer else colors.onSurface
    val secondary = if (urgent) colors.onErrorContainer else colors.onSurfaceVariant

    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(background)
                .cornerRadius(12.dp)
                .padding(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        ) {
            CheckBox(
                checked = false,
                onCheckedChange = actionRunCallback<CompleteTaskAction>(
                    actionParametersOf(CompleteTaskAction.TaskIdKey to task.id),
                ),
            )
            Column(
                modifier = GlanceModifier.defaultWeight()
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (category != null) {
                        ColorDot(ColorProvider(parseColor(category.color)), 8)
                        Spacer(GlanceModifier.size(5.dp))
                    }
                    Text(
                        task.title,
                        maxLines = 2,
                        style = TextStyle(fontSize = 14.sp, color = textColor),
                    )
                }
                task.deadline?.let { deadline ->
                    val repeat = if (task.recurrence != null) " 🔁" else ""
                    Text(
                        if (task.isOverdue(now)) "Atrasada · ${DeadlineFormat.absolute(deadline, now, task.allDay)}$repeat"
                        else "⏰ ${DeadlineFormat.absolute(deadline, now, task.allDay)}$repeat",
                        style = TextStyle(
                            fontSize = 11.sp,
                            fontWeight = if (urgent) FontWeight.Bold else FontWeight.Normal,
                            color = secondary,
                        ),
                    )
                }
            }
        }
        Spacer(GlanceModifier.height(4.dp))
    }
}
