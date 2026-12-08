package com.kiwilist.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiwilist.R
import com.kiwilist.data.Category
import com.kiwilist.data.DeadlineFormat
import com.kiwilist.data.groupByCategory
import com.kiwilist.data.reorderWithinGroup
import com.kiwilist.data.Task
import com.kiwilist.data.TaskRepository
import com.kiwilist.data.displayOrder
import com.kiwilist.data.isOverdue
import com.kiwilist.data.isUrgent
import com.kiwilist.data.dependencyCandidates
import com.kiwilist.data.visibleFrom
import com.kiwilist.data.waiting
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    repository: TaskRepository,
    openAddDialog: Boolean,
    onAddDialogOpened: () -> Unit,
) {
    val tasks by repository.tasks.collectAsStateWithLifecycle()
    val alertHours by repository.alertHours.collectAsStateWithLifecycle()
    val syncCode by repository.syncCode.collectAsStateWithLifecycle()
    val categories by repository.categories.collectAsStateWithLifecycle()
    val byCategory by repository.byCategory.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { repository.ensureLoaded() }

    // Relógio: atualiza cores e "em 5h" a cada 30 segundos enquanto o app está aberto.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    // Cópia local das linhas, para o arrastar ser instantâneo; a ordem é salva ao soltar.
    var dragging by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(buildRows(tasks, categories, byCategory, now, alertHours)) }
    LaunchedEffect(tasks, categories, byCategory, now, alertHours, dragging) {
        if (!dragging) rows = buildRows(tasks, categories, byCategory, now, alertHours)
    }
    val pending = rows.filterIsInstance<TaskRow>()
    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    val completed = remember(tasks) {
        tasks.filter { it.done }.sortedByDescending { it.completedAt ?: 0L }
    }
    val scheduled = remember(tasks, now) { tasks.waiting(now) }
    val byId = remember(tasks) { tasks.associateBy { it.id } }
    // Quantas tarefas condicionais cada tarefa libera ao ser concluída.
    val unlocks = remember(tasks) {
        tasks.filter { !it.done && it.dependsOn != null }.groupingBy { it.dependsOn!! }.eachCount()
    }
    val urgentCount = pending.count { it.urgent }

    var showScheduled by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showAlertSettings by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }
    var showCategories by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Task?>(null) }

    LaunchedEffect(openAddDialog) {
        if (openAddDialog) {
            showAdd = true
            onAddDialogOpened()
        }
    }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        // Só tarefas não vermelhas, e só dentro do mesmo grupo (categoria ou lista toda).
        val fromIndex = rows.indexOfFirst { it.key == from.key }
        val toIndex = rows.indexOfFirst { it.key == to.key }
        val a = rows.getOrNull(fromIndex) as? TaskRow ?: return@rememberReorderableLazyListState
        val b = rows.getOrNull(toIndex) as? TaskRow ?: return@rememberReorderableLazyListState
        if (a.urgent || b.urgent || a.group != b.group) return@rememberReorderableLazyListState
        rows = rows.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    fun saveOrder() {
        // Cada grupo mantém as suas "vagas" na ordem global, agora na nova ordem.
        var global = tasks.displayOrder(now, alertHours).map { it.id }
        rows.filterIsInstance<TaskRow>().filter { !it.urgent }.groupBy { it.group }.values
            .forEach { group -> global = reorderWithinGroup(global, group.map { it.task.id }) }
        scope.launch {
            repository.reorder(global)
            dragging = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("KiwiList", fontWeight = FontWeight.Bold)
                        Text(
                            buildString {
                                append(
                                    when (pending.size) {
                                        0 -> "Nada pendente"
                                        1 -> "1 tarefa pendente"
                                        else -> "${pending.size} tarefas pendentes"
                                    },
                                )
                                if (urgentCount > 0) append(" · $urgentCount urgente${if (urgentCount > 1) "s" else ""}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSync = true }) {
                        Icon(
                            painterResource(R.drawable.ic_cloud),
                            contentDescription = "Sincronizar com o PC",
                            tint = if (syncCode != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    TextButton(onClick = { showAlertSettings = true }) {
                        Icon(painterResource(R.drawable.ic_alarm), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (alertHours == 168) "1 sem" else "${alertHours}h")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text("Nova tarefa") },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "view_toggle") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    FilterChip(
                        selected = !byCategory,
                        onClick = { repository.setByCategory(false) },
                        label = { Text("Todas") },
                    )
                    FilterChip(
                        selected = byCategory,
                        onClick = { repository.setByCategory(true) },
                        label = { Text("Por categoria") },
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showCategories = true }) { Text("Categorias") }
                }
            }

            if (pending.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nenhuma tarefa pendente.\nToque em \"Nova tarefa\" para começar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    )
                }
            }

            items(rows, key = { it.key }) { row ->
                if (row is HeaderRow) {
                    GroupHeader(row)
                    return@items
                }
                val task = (row as TaskRow).task
                val urgent = row.urgent
                ReorderableItem(reorderState, key = row.key, enabled = !urgent) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                    val onDragStarted: (androidx.compose.ui.geometry.Offset) -> Unit = {
                        dragging = true
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                    PendingTaskItem(
                        task = task,
                        // Dentro do bloco da própria categoria a bolinha seria repetitiva.
                        category = task.categoryId?.let { categoriesById[it] }?.takeIf { !byCategory || urgent },
                        unlockCount = unlocks[task.id] ?: 0,
                        now = now,
                        urgent = urgent,
                        elevation = elevation,
                        onCheck = { scope.launch { repository.setDone(task.id, true) } },
                        onClick = { editing = task },
                        // Vermelhas ficam fixas no topo: sem alça de arrastar.
                        handleModifier = if (urgent) null else Modifier.draggableHandle(
                            onDragStarted = onDragStarted,
                            onDragStopped = { saveOrder() },
                        ),
                        rowModifier = if (urgent) Modifier else Modifier.longPressDraggableHandle(
                            onDragStarted = onDragStarted,
                            onDragStopped = { saveOrder() },
                        ),
                    )
                }
            }

            if (scheduled.isNotEmpty()) {
                item(key = "scheduled_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { showScheduled = !showScheduled }
                            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
                    ) {
                        Text(
                            "Em espera (${scheduled.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (showScheduled) "Ocultar" else "Mostrar",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (showScheduled) {
                    items(scheduled, key = { "sched_${it.id}" }) { task ->
                        ScheduledTaskItem(
                            task = task,
                            waitingFor = task.dependsOn?.let { byId[it] }?.takeIf { !it.done },
                            onClick = { editing = task },
                            onDelete = { scope.launch { repository.delete(task.id) } },
                        )
                    }
                }
            }

            if (completed.isNotEmpty()) {
                item(key = "completed_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp),
                    ) {
                        Text(
                            "Concluídas (${completed.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { scope.launch { repository.clearCompleted() } }) {
                            Text("Limpar")
                        }
                    }
                }
                items(completed, key = { "done_${it.id}" }) { task ->
                    CompletedTaskItem(
                        task = task,
                        onUncheck = { scope.launch { repository.setDone(task.id, false) } },
                        onDelete = { scope.launch { repository.delete(task.id) } },
                    )
                }
            }
        }
    }

    if (showAdd) {
        TaskDialog(
            task = null,
            candidates = tasks.dependencyCandidates(null),
            categories = categories,
            onManageCategories = { showCategories = true },
            onDismiss = { showAdd = false },
            onSave = { title, deadline, recurrence, leadDays, hideUntilLead, dependsOn, allDay, categoryId ->
                scope.launch {
                    repository.add(title, deadline, recurrence, leadDays, hideUntilLead, dependsOn, allDay, categoryId)
                }
                showAdd = false
            },
        )
    }

    editing?.let { task ->
        TaskDialog(
            task = task,
            candidates = tasks.dependencyCandidates(task.id),
            categories = categories,
            onManageCategories = { showCategories = true },
            onDismiss = { editing = null },
            onSave = { title, deadline, recurrence, leadDays, hideUntilLead, dependsOn, allDay, categoryId ->
                scope.launch {
                    repository.edit(
                        task.id, title, deadline, recurrence, leadDays, hideUntilLead, dependsOn, allDay, categoryId,
                    )
                }
                editing = null
            },
            onDelete = {
                scope.launch { repository.delete(task.id) }
                editing = null
            },
        )
    }

    if (showCategories) {
        CategoriesDialog(
            categories = categories,
            counts = remember(tasks) { tasks.mapNotNull { it.categoryId }.groupingBy { it }.eachCount() },
            onAdd = { name, color -> scope.launch { repository.addCategory(name, color) } },
            onEdit = { id, name, color -> scope.launch { repository.editCategory(id, name, color) } },
            onMove = { id, delta -> scope.launch { repository.moveCategory(id, delta) } },
            onDelete = { id -> scope.launch { repository.deleteCategory(id) } },
            onDismiss = { showCategories = false },
        )
    }

    if (showSync) {
        SyncDialog(
            code = syncCode,
            onCreate = { repository.createSync() },
            onJoin = { repository.joinSync(it) },
            onStop = { repository.stopSync() },
            onDismiss = { showSync = false },
        )
    }

    if (showAlertSettings) {
        AlertSettingsDialog(
            current = alertHours,
            onDismiss = { showAlertSettings = false },
            onSelect = { scope.launch { repository.setAlertHours(it) } },
        )
    }
}

/** Linha da lista de pendentes: cabeçalho de bloco ou tarefa. */
private sealed interface ListRow { val key: Any }

private data class HeaderRow(
    override val key: String,
    val title: String,
    val count: Int,
    /** Cor do bloco; null = "Urgentes" (vermelho) ou "Sem categoria" (cinza). */
    val category: Category?,
    val urgent: Boolean = false,
) : ListRow

private data class TaskRow(
    val task: Task,
    val urgent: Boolean,
    /** Tarefas só podem ser arrastadas entre linhas do mesmo grupo. */
    val group: String,
) : ListRow {
    override val key: Any get() = task.id
}

private fun buildRows(
    tasks: List<Task>,
    categories: List<Category>,
    byCategory: Boolean,
    now: Long,
    alertHours: Int,
): List<ListRow> {
    val ordered = tasks.displayOrder(now, alertHours)
    val isUrgent = { t: Task -> t.isUrgent(now, alertHours) }
    if (!byCategory) return ordered.map { TaskRow(it, isUrgent(it), "all") }

    val (urgent, groups) = groupByCategory(ordered, categories, isUrgent)
    return buildList {
        if (urgent.isNotEmpty()) {
            add(HeaderRow("h_urgent", "Urgentes", urgent.size, null, urgent = true))
            urgent.forEach { add(TaskRow(it, true, "urgent")) }
        }
        groups.forEach { g ->
            val group = g.category?.id?.toString() ?: "none"
            add(HeaderRow("h_$group", g.category?.name ?: "Sem categoria", g.tasks.size, g.category))
            g.tasks.forEach { add(TaskRow(it, false, group)) }
        }
    }
}

@Composable
private fun GroupHeader(row: HeaderRow) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
    ) {
        when {
            row.category != null -> CategoryDot(row.category, 12.dp)
            row.urgent -> Box(Modifier.size(12.dp).background(colors.error, CircleShape))
            else -> Box(Modifier.size(12.dp).background(colors.outline, CircleShape))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            row.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (row.urgent) colors.error else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            "  ${row.count}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun PendingTaskItem(
    task: Task,
    /** Bolinha de cor ao lado do título (null = não mostrar). */
    category: Category?,
    unlockCount: Int,
    now: Long,
    urgent: Boolean,
    elevation: Dp,
    onCheck: () -> Unit,
    onClick: () -> Unit,
    /** null = tarefa fixa (vermelha), sem alça de arrastar. */
    handleModifier: Modifier?,
    rowModifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container = if (urgent) colors.errorContainer else colors.surfaceContainer
    val content = if (urgent) colors.onErrorContainer else colors.onSurface
    val secondary = if (urgent) colors.onErrorContainer else colors.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = content,
        shadowElevation = elevation,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = rowModifier.clickable(onClick = onClick).padding(start = 10.dp),
        ) {
            Box(
                Modifier.width(4.dp).height(28.dp)
                    .background(if (urgent) colors.error else Color.Transparent, RoundedCornerShape(2.dp)),
            )
            Checkbox(
                checked = false,
                onCheckedChange = { onCheck() },
                colors = CheckboxDefaults.colors(uncheckedColor = secondary),
            )
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (category != null) {
                        CategoryDot(category, 9.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                task.deadline?.let { deadline ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_alarm),
                            contentDescription = null,
                            tint = secondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            DeadlineFormat.full(task, now),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (task.isOverdue(now)) FontWeight.Bold else FontWeight.Normal,
                            color = secondary,
                        )
                    }
                    task.recurrence?.let { rule ->
                        Text(
                            "🔁 ${DeadlineFormat.recurrence(rule, deadline, task.anchorDay)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = secondary,
                        )
                    }
                }
                if (unlockCount > 0) {
                    Text(
                        if (unlockCount == 1) "🔗 Libera 1 tarefa" else "🔗 Libera $unlockCount tarefas",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondary,
                    )
                }
            }
            if (handleModifier != null) {
                IconButton(onClick = {}, modifier = handleModifier) {
                    Icon(
                        painterResource(R.drawable.ic_drag_handle),
                        contentDescription = "Arrastar para reordenar",
                        tint = secondary,
                    )
                }
            } else {
                Spacer(Modifier.width(16.dp))
            }
        }
    }
}

@Composable
private fun ScheduledTaskItem(task: Task, waitingFor: Task?, onClick: () -> Unit, onDelete: () -> Unit) {
    val deadline = task.deadline
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 26.dp, end = 12.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildList {
                    waitingFor?.let { add("🔗 Depois de: ${it.title}") }
                    task.visibleFrom()?.let { add("Aparece em ${DeadlineFormat.shortDate(it)}") }
                    deadline?.let { d ->
                        add("vence ${DeadlineFormat.absolute(d, allDay = task.allDay)}")
                        task.recurrence?.let { add("🔁 ${DeadlineFormat.recurrence(it, d, task.anchorDay)}") }
                    }
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = "Excluir",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CompletedTaskItem(task: Task, onUncheck: () -> Unit, onDelete: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp),
    ) {
        Checkbox(checked = true, onCheckedChange = { onUncheck() })
        Text(
            task.title,
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = TextDecoration.LineThrough,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = "Excluir",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
