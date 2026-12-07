package com.kiwilist

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kiwilist.data.TaskRepository
import com.kiwilist.ui.KiwiTheme
import com.kiwilist.ui.TaskListScreen

class MainActivity : ComponentActivity() {

    /** true quando o app foi aberto pelo botão "+" do widget. */
    private var openAddDialog by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)

        val repository = TaskRepository.get(this)
        setContent {
            KiwiTheme {
                TaskListScreen(
                    repository = repository,
                    openAddDialog = openAddDialog,
                    onAddDialogOpened = { openAddDialog = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_ADD, false) == true) {
            openAddDialog = true
            intent.removeExtra(EXTRA_OPEN_ADD)
        }
    }

    companion object {
        const val EXTRA_OPEN_ADD = "open_add"
    }
}
