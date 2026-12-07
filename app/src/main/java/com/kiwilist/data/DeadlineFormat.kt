package com.kiwilist.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/** Textos de prazo em português: "Hoje 18:00", "em 5h", "atrasada há 2h"... */
object DeadlineFormat {
    private val ptBr: Locale = Locale.forLanguageTag("pt-BR")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val weekdayFmt = DateTimeFormatter.ofPattern("EEE dd/MM", ptBr)
    private val fullFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /** "Hoje 18:00"; sem horário ([allDay]) só o dia: "Hoje", "Sex 12/12". */
    fun absolute(deadline: Long, now: Long = System.currentTimeMillis(), allDay: Boolean = false): String {
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(deadline).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val date = dt.toLocalDate()
        val time = dt.format(timeFmt)
        val day = when (date) {
            today -> "Hoje"
            today.plusDays(1) -> "Amanhã"
            today.minusDays(1) -> "Ontem"
            else -> if (date.year == today.year) {
                dt.format(weekdayFmt).replace(".", "").replaceFirstChar { it.uppercase() }
            } else {
                dt.format(fullFmt)
            }
        }
        return if (allDay) day else "$day $time"
    }

    /**
     * "em 4h", "atrasada há 2h". Sem horário conta em dias: "em 3 dias", "atrasada há 2 dias";
     * hoje/amanhã/ontem não precisam de complemento (null).
     */
    fun relative(deadline: Long, now: Long = System.currentTimeMillis(), allDay: Boolean = false): String? {
        if (allDay) {
            val zone = ZoneId.systemDefault()
            val days = java.time.temporal.ChronoUnit.DAYS.between(
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
                Instant.ofEpochMilli(deadline).atZone(zone).toLocalDate(),
            )
            return when {
                days in -1..1 -> if (days == -1L) "atrasada" else null
                days > 1 -> "em $days dias"
                else -> "atrasada há ${-days} dias"
            }
        }
        val diff = deadline - now
        return if (diff < 0) "atrasada há ${duration(-diff)}" else "em ${duration(diff)}"
    }

    /** "Hoje 18:00 · em 4h" ou, sem horário, "Sex 12/12 · em 6 dias". */
    fun full(task: Task, now: Long = System.currentTimeMillis()): String {
        val deadline = task.deadline ?: return ""
        val abs = absolute(deadline, now, task.allDay)
        return relative(deadline, now, task.allDay)?.let { "$abs · $it" } ?: abs
    }

    private fun duration(ms: Long): String {
        val minutes = ms / 60_000
        val hours = minutes / 60
        val days = hours / 24
        return when {
            minutes < 60 -> "${max(1, minutes)} min"
            hours < 48 -> "${hours}h"
            else -> "$days dias"
        }
    }

    /** "Todo mês, dia 10", "Toda semana (dom)"... */
    fun recurrence(rule: Recurrence, deadline: Long, anchorDay: Int? = null): String {
        val dt = Instant.ofEpochMilli(deadline).atZone(ZoneId.systemDefault())
        return when (rule) {
            Recurrence.DAILY -> "Todo dia"
            Recurrence.WEEKLY -> "Toda semana (" +
                dt.format(DateTimeFormatter.ofPattern("EEE", ptBr)).replace(".", "") + ")"
            Recurrence.BIWEEKLY -> "A cada 2 semanas (" +
                dt.format(DateTimeFormatter.ofPattern("EEE", ptBr)).replace(".", "") + ")"
            Recurrence.MONTHLY -> "Todo mês, dia ${anchorDay ?: dt.dayOfMonth}"
            Recurrence.YEARLY -> "Todo ano, " + dt.format(DateTimeFormatter.ofPattern("dd/MM"))
        }
    }

    /** "03/01" — data curta. */
    fun shortDate(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM"))

    /** Próxima meia-noite local, em milissegundos. */
    fun nextMidnight(now: Long = System.currentTimeMillis()): Long {
        val zone = ZoneId.systemDefault()
        val tomorrow: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        return tomorrow.atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
