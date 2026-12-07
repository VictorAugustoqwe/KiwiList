package com.kiwilist.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.kiwilist.data.DeadlineFormat
import com.kiwilist.data.TaskRepository
import com.kiwilist.data.nextDeadlineChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Mantém o widget em dia:
 * - redesenha quando as tarefas mudam;
 * - agenda um único alarme para o próximo momento em que uma tarefa deve ficar
 *   vermelha (ou vencer), para o widget mudar de cor mesmo com o app fechado.
 *
 * O alarme é "inexato" e não acorda o celular: se a tela estiver desligada,
 * ele espera o celular acordar. Por isso não gasta bateria.
 */
object WidgetRefresher {

    suspend fun refresh(context: Context) {
        try {
            KiwiWidget().updateAll(context)
        } catch (_: Exception) {
            // Nenhum widget na tela inicial.
        }
        scheduleNext(context)
    }

    suspend fun scheduleNext(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, WidgetRefreshReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val hasWidget = try {
            GlanceAppWidgetManager(context).getGlanceIds(KiwiWidget::class.java).isNotEmpty()
        } catch (_: Exception) {
            false
        }
        val repository = TaskRepository.get(context)
        repository.ensureLoaded()
        val now = System.currentTimeMillis()
        val next = if (hasWidget) {
            nextDeadlineChange(
                tasks = repository.tasks.value,
                alertHours = repository.alertHours.value,
                now = now,
                nextMidnight = DeadlineFormat.nextMidnight(now),
            )
        } else {
            null
        }

        if (next == null) {
            alarmManager.cancel(intent)
        } else {
            alarmManager.set(AlarmManager.RTC, next + 1_000, intent)
        }
    }
}

class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetRefresher.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
