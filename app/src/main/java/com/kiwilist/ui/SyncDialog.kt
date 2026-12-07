package com.kiwilist.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kiwilist.data.CloudSync
import kotlinx.coroutines.launch

/** Liga/desliga a sincronização com o PC e mostra o código secreto. */
@Composable
fun SyncDialog(
    code: String?,
    onCreate: suspend () -> Unit,
    onJoin: suspend (String) -> Boolean,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var confirmStop by remember { mutableStateOf(false) }

    fun run(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                error = "Não foi possível falar com a nuvem. Confira a internet e tente de novo.\n(${e.message})"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sincronizar com o PC") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    !CloudSync.isConfigured -> Text(
                        "Esta versão do app ainda não está ligada a um projeto Firebase.",
                    )

                    code != null -> {
                        Text("Sincronização ligada. Para ver suas tarefas no PC, abra a página do KiwiList e digite este código:")
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SelectionContainer {
                                Text(
                                    // Duas linhas de 3 blocos, para não quebrar no meio de um bloco.
                                    CloudSync.pretty(code).chunked(15).joinToString("\n") { it.trim('-') },
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                context.getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText("Código KiwiList", CloudSync.pretty(code)))
                                Toast.makeText(context, "Código copiado", Toast.LENGTH_SHORT).show()
                            }) { Text("Copiar") }
                            OutlinedButton(onClick = { confirmStop = true }) { Text("Desligar") }
                        }
                        Text(
                            "Guarde o código: quem tiver ele consegue ver e editar suas tarefas. " +
                                "Ele também serve para recuperar a lista num celular novo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    joining -> {
                        Text("Digite o código que aparece no outro aparelho.")
                        OutlinedTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            placeholder = { Text("ABCD-EFGH-...") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Atenção: as tarefas deste celular serão substituídas pelas da nuvem.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Button(
                            enabled = !busy && CloudSync.normalize(typed).length == CloudSync.CODE_LENGTH,
                            onClick = {
                                run {
                                    if (!onJoin(typed)) error = "Código não encontrado."
                                }
                            },
                        ) { Text("Conectar") }
                    }

                    else -> {
                        Text(
                            "Suas tarefas serão copiadas para a nuvem (Firebase, gratuito) e você " +
                                "poderá vê-las e editá-las no navegador do PC, sem login. " +
                                "O app continua funcionando sem internet.",
                        )
                        Button(enabled = !busy, onClick = { run { onCreate() } }, modifier = Modifier.fillMaxWidth()) {
                            Text("Ligar sincronização")
                        }
                        TextButton(onClick = { joining = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Já tenho um código")
                        }
                    }
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp))
                        Text("Conectando…")
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Desligar sincronização?") },
            text = {
                Text(
                    "As tarefas continuam neste celular, mas deixam de aparecer atualizadas no PC. " +
                        "Para religar depois, use \"Já tenho um código\" com o mesmo código.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onStop()
                    confirmStop = false
                }) { Text("Desligar") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Cancelar") } },
        )
    }
}
