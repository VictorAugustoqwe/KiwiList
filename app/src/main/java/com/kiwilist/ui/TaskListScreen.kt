package com.kiwilist.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import com.kiwilist.data.DeadlineFormat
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

    // Cópia local da lista, para o arrastar ser instantâneo; é salva ao soltar.
    var dragging by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(tasks.displayOrder(now, alertHours)) }
    LaunchedEffect(tasks, now, alertHours, dragging) {
        if (!dragging) pending = tasks.displayOrder(now, alertHours)
    }
    val completed = remember(tasks) {
        tasks.filter { it.done }.sortedByDescending { it.completedAt ?: 0L }
    }
    val scheduled = remember(tasks, now) { tasks.waiting(now) }
    val byId = remember(tasks) { tasks.associateBy { it.id } }
    // Quantas tarefas condicionais cada tarefa libera ao ser concluída.
    val unlocks = remember(tasks) {
        tasks.filter { !it.done && it.dependsOn != null }.groupingBy { it.dependsOn!! }.eachCount()
    }
    // As vermelhas ficam fixas no topo; só as demais podem ser arrastadas.
    val urgentCount = pending.count { it.isUrgent(now, alertHours) }

    var showScheduled by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showAlertSettings by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Task?>(null) }

    LaunchedEffect(openAddDialog) {
        if (openAddDialog) {
            showAdd = true
            onAddDialogOpened()
        }
    }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val movable = urgentCount until pending.size
        if (from.index !in movable || to.index !in movable) {
            return@rememberReorderableLazyListState
        }
        pending = pending.toMutableList().apply { add(to.index, removeAt(from.index)) }
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    fun saveOrder() {
        val ids = pending.map { it.id }
        scope.launch {
            repository.reorder(ids)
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

            items(pending, key = { it.id }) { task ->
                val urgent = task.isUrgent(now, alertHours)
                ReorderableItem(reorderState, key = task.id, enabled = !urgent) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                    val onDragStarted: (androidx.compose.ui.geometry.Offset) -> Unit = {
                        dragging = true
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                    PendingTaskItem(
                        task = task,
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
            onDismiss = { showAdd = false },
            onSave = { title, deadline, recurrence, leadDays, dependsOn ->
                scope.launch { repository.add(title, deadline, recurrence, leadDays, dependsOn) }
                showAdd = false
            },
        )
    }

    editing?.let { task ->
        TaskDialog(
            task = task,
            candidates = tasks.dependencyCandidates(task.id),
            onDismiss = { editing = null },
            onSave = { title, deadline, recurrence, leadDays, dependsOn ->
                scope.launch { repository.edit(task.id, title, deadline, recurrence, leadDays, dependsOn) }
                editing = null
            },
            onDelete = {
                scope.launch { repository.delete(task.id) }
                editing = null
            },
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

@Composable
private fun PendingTaskItem(
    task: Task,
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
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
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
                            "${DeadlineFormat.absolute(deadline, now)} · ${DeadlineFormat.relative(deadline, now)}",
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
                        add("vence ${DeadlineFormat.absolute(d)}")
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
