package com.kiwilist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiwilist.R
import com.kiwilist.data.Category

/** "#RRGGBB" → cor do Compose. */
fun categoryColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)

/** Bolinha com a cor da categoria. */
@Composable
fun CategoryDot(category: Category, size: Dp = 10.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(categoryColor(category.color), CircleShape))
}

/** Lista de categorias: criar, renomear/mudar cor, mudar a ordem dos blocos e excluir. */
@Composable
fun CategoriesDialog(
    categories: List<Category>,
    /** Quantas tarefas (pendentes ou não) cada categoria tem. */
    counts: Map<Long, Int>,
    onAdd: (name: String, color: String) -> Unit,
    onEdit: (id: Long, name: String, color: String) -> Unit,
    onMove: (id: Long, delta: Int) -> Unit,
    onDelete: (id: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<Category?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categorias") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (categories.isEmpty()) {
                    Text(
                        "Nenhuma categoria ainda. Crie uma para agrupar suas tarefas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "A ordem abaixo é a ordem dos blocos na visão \"Por categoria\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                categories.forEachIndexed { i, c ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).clickable { editing = c }.padding(vertical = 10.dp),
                        ) {
                            CategoryDot(c, 14.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Text(
                                "  ${counts[c.id] ?: 0}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onMove(c.id, -1) }, enabled = i > 0) { Text("↑") }
                        IconButton(onClick = { onMove(c.id, +1) }, enabled = i < categories.lastIndex) { Text("↓") }
                        IconButton(onClick = { deleting = c }) {
                            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Excluir ${c.name}")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { creating = true }) { Text("+ Nova categoria") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )

    if (creating) {
        CategoryEditDialog(
            category = null,
            defaultColor = Category.PALETTE[categories.size % Category.PALETTE.size],
            onSave = { name, color -> onAdd(name, color); creating = false },
            onDismiss = { creating = false },
        )
    }
    editing?.let { c ->
        CategoryEditDialog(
            category = c,
            onSave = { name, color -> onEdit(c.id, name, color); editing = null },
            onDismiss = { editing = null },
        )
    }
    deleting?.let { c ->
        val n = counts[c.id] ?: 0
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Excluir \"${c.name}\"?") },
            text = {
                Text(
                    if (n == 0) "A categoria não tem tarefas."
                    else "As $n tarefa(s) dela não serão apagadas: passam para \"Sem categoria\".",
                )
            },
            confirmButton = {
                TextButton(onClick = { onDelete(c.id); deleting = null }) {
                    Text("Excluir", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
}

/** Criar (category == null) ou editar nome e cor de uma categoria. */
@Composable
fun CategoryEditDialog(
    category: Category?,
    onSave: (name: String, color: String) -> Unit,
    onDismiss: () -> Unit,
    /** Cor inicial de uma categoria nova (a próxima da paleta, para não repetir). */
    defaultColor: String = Category.PALETTE.first(),
) {
    var name by remember { mutableStateOf(category?.name ?: "") }
    var color by remember { mutableStateOf(category?.color ?: defaultColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (category == null) "Nova categoria" else "Editar categoria") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("Ex.: Trabalho, Casa") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text("Cor", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Category.PALETTE.forEach { hex ->
                        val selected = hex == color
                        Box(
                            Modifier
                                .size(36.dp)
                                .background(categoryColor(hex), CircleShape)
                                .then(
                                    if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier,
                                )
                                .clickable { color = hex },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = name.isNotBlank()) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
