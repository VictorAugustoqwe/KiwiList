package com.kiwilist.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.kiwilist.R
import com.kiwilist.data.Category
import com.kiwilist.data.DeadlineFormat
import com.kiwilist.data.Recurrence
import com.kiwilist.data.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

private enum class PickerStep { DATE, TIME }

/** Prazo sem horário escolhido vale até o fim do dia. */
private val END_OF_DAY: LocalTime = LocalTime.of(23, 59)

/** Diálogo para criar (task == null) ou editar uma tarefa. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDialog(
    task: Task?,
    onDismiss: () -> Unit,
    /** Tarefas que podem ser escolhidas em "Depende de". */
    candidates: List<Task>,
    /** Categorias disponíveis e o atalho para criar/gerenciar. */
    categories: List<Category>,
    onManageCategories: () -> Unit,
    onSave: (
        title: String,
        deadline: Long?,
        recurrence: Recurrence?,
        leadDays: Int,
        hideUntilLead: Boolean,
        dependsOn: Long?,
        allDay: Boolean,
        categoryId: Long?,
    ) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var title by remember { mutableStateOf(task?.title ?: "") }
    var deadline by remember { mutableStateOf(task?.deadline) }
    /** Prazo sem horário (guardado como 23:59). */
    var allDay by remember { mutableStateOf(task?.allDay ?: false) }
    var recurrence by remember { mutableStateOf(task?.recurrence) }
    var leadDays by remember { mutableStateOf(task?.leadDays ?: Task.DEFAULT_LEAD_DAYS) }
    /** Sem repetição: "Sempre" (false) ou "Perto do prazo" (true). */
    var hideUntilLead by remember { mutableStateOf(task?.hideUntilLead ?: false) }
    var dependsOn by remember { mutableStateOf(task?.dependsOn) }
    var categoryId by remember { mutableStateOf(task?.categoryId) }
    var pickingDependency by remember { mutableStateOf(false) }
    val save = {
        val rule = recurrence.takeIf { deadline != null }
        onSave(
            title, deadline, rule, leadDays, hideUntilLead && rule == null && deadline != null,
            dependsOn.takeIf { rule == null }, allDay && deadline != null,
            categoryId?.takeIf { id -> categories.any { it.id == id } },
        )
    }
    var step by remember { mutableStateOf<PickerStep?>(null) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    val focus = remember { FocusRequester() }
    val canSave = title.isNotBlank()

    LaunchedEffect(Unit) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (task == null) "Nova tarefa" else "Editar tarefa") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text("O que precisa ser feito?") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        if (canSave) save()
                    }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Spacer(Modifier.height(16.dp))
                Text("Categoria", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = categoryId == null,
                        onClick = { categoryId = null },
                        label = { Text("Nenhuma") },
                    )
                    categories.forEach { c ->
                        FilterChip(
                            selected = categoryId == c.id,
                            onClick = { categoryId = c.id },
                            label = { Text(c.name) },
                            leadingIcon = { CategoryDot(c) },
                        )
                    }
                    TextButton(onClick = onManageCategories) {
                        Text(if (categories.isEmpty()) "+ Criar categoria" else "Gerenciar…")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Prazo (opcional)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                val current = deadline
                if (current == null) {
                    OutlinedButton(onClick = { step = PickerStep.DATE }) {
                        Icon(painterResource(R.drawable.ic_alarm), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Adicionar prazo")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InputChip(
                            selected = true,
                            onClick = { step = PickerStep.DATE },
                            label = { Text(DeadlineFormat.absolute(current, allDay = allDay)) },
                            leadingIcon = {
                                Icon(painterResource(R.drawable.ic_alarm), null, Modifier.size(18.dp))
                            },
                        )
                        IconButton(onClick = { deadline = null; allDay = false; recurrence = null }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Remover prazo")
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Repetir", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = recurrence == null,
                            onClick = { recurrence = null },
                            label = { Text("Não") },
                        )
                        Recurrence.entries.forEach { r ->
                            FilterChip(
                                selected = recurrence == r,
                                onClick = { recurrence = r },
                                label = { Text(r.label) },
                            )
                        }
                    }
                    recurrence?.let { r ->
                        Text(
                            DeadlineFormat.recurrence(r, current),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Recorrentes sempre aparecem N dias antes; as demais, se o usuário quiser.
                    Spacer(Modifier.height(12.dp))
                    Text("Aparecer na lista", style = MaterialTheme.typography.labelLarge)
                    if (recurrence == null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !hideUntilLead,
                                onClick = { hideUntilLead = false },
                                label = { Text("Sempre") },
                            )
                            FilterChip(
                                selected = hideUntilLead,
                                onClick = { hideUntilLead = true },
                                label = { Text("Perto do prazo") },
                            )
                        }
                    }
                    if (recurrence != null || hideUntilLead) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "A partir de",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { if (leadDays > 0) leadDays-- }) { Text("−") }
                            Text(
                                when (leadDays) {
                                    0 -> "no dia"
                                    1 -> "1 dia antes"
                                    else -> "$leadDays dias antes"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            IconButton(onClick = { if (leadDays < 60) leadDays++ }) { Text("+") }
                        }
                        Text(
                            "Até lá ela fica em \"Em espera\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Condicional: só para tarefas que não repetem.
                if (recurrence == null || deadline == null) {
                    Spacer(Modifier.height(16.dp))
                    Text("Depende de (opcional)", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    val parent = dependsOn?.let { id -> candidates.firstOrNull { it.id == id } }
                    if (parent == null) {
                        OutlinedButton(
                            onClick = { pickingDependency = true },
                            enabled = candidates.isNotEmpty(),
                        ) {
                            Text("🔗  Escolher tarefa")
                        }
                        Text(
                            if (candidates.isEmpty()) "Nenhuma tarefa pendente para escolher."
                            else "Esta tarefa só aparece depois que a escolhida for concluída.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            InputChip(
                                selected = true,
                                onClick = { pickingDependency = true },
                                label = {
                                    Text(parent.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                leadingIcon = { Text("🔗") },
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            IconButton(onClick = { dependsOn = null }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remover dependência")
                            }
                        }
                        Text(
                            "Só aparece depois que \"${parent.title}\" for concluída.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = canSave) {
                Text("Salvar")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Excluir", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )

    if (pickingDependency) {
        AlertDialog(
            onDismissRequest = { pickingDependency = false },
            title = { Text("Depende de qual tarefa?") },
            text = {
                LazyColumn {
                    items(candidates, key = { it.id }) { c ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { dependsOn = c.id; pickingDependency = false }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = dependsOn == c.id,
                                onClick = { dependsOn = c.id; pickingDependency = false },
                            )
                            Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingDependency = false }) { Text("Cancelar") }
            },
        )
    }

    val zone = ZoneId.systemDefault()
    when (step) {
        PickerStep.DATE -> {
            // O DatePicker trabalha com meia-noite em UTC do dia escolhido.
            val initialDate = deadline?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                ?: LocalDate.now(zone)
            val todayUtc = LocalDate.now(zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val dateState = rememberDatePickerState(
                initialSelectedDateMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= todayUtc
                },
            )
            DatePickerDialog(
                onDismissRequest = { step = null },
                confirmButton = {
                    val selected = dateState.selectedDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    Row {
                        // Sem horário: vale até o fim do dia (23:59).
                        TextButton(
                            enabled = selected != null,
                            onClick = {
                                deadline = selected!!.atTime(END_OF_DAY).atZone(zone).toInstant().toEpochMilli()
                                allDay = true
                                step = null
                            },
                        ) { Text("Sem horário") }
                        TextButton(
                            enabled = selected != null,
                            onClick = {
                                pickedDate = selected
                                step = PickerStep.TIME
                            },
                        ) { Text("Definir horário") }
                    }
                },
                dismissButton = { TextButton(onClick = { step = null }) { Text("Cancelar") } },
            ) {
                DatePicker(state = dateState)
            }
        }

        PickerStep.TIME -> {
            val initialTime = deadline?.takeIf { !allDay }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
                ?: LocalTime.of(18, 0)
            val timeState = rememberTimePickerState(
                initialHour = initialTime.hour,
                initialMinute = initialTime.minute,
                is24Hour = true,
            )
            AlertDialog(
                onDismissRequest = { step = null },
                title = { Text("Horário") },
                text = { TimePicker(state = timeState) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val date = pickedDate ?: LocalDate.now(zone)
                            deadline = date.atTime(timeState.hour, timeState.minute)
                                .atZone(zone).toInstant().toEpochMilli()
                            allDay = false
                            step = null
                        },
                    ) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { step = null }) { Text("Cancelar") } },
            )
        }

        null -> Unit
    }
}

/** Diálogo para escolher quantas horas antes do prazo a tarefa fica vermelha. */
@Composable
fun AlertSettingsDialog(current: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val options = listOf(1, 2, 3, 6, 12, 24, 48, 72, 168)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alerta de prazo") },
        text = {
            Column {
                Text(
                    "A tarefa fica vermelha quando faltar menos de:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                options.chunked(3).forEach { row ->
                    Row {
                        row.forEach { h ->
                            FilterChip(
                                selected = h == current,
                                onClick = { onSelect(h) },
                                label = { Text(if (h == 168) "1 semana" else "${h}h") },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}
