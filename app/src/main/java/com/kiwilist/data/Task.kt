package com.kiwilist.data

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

enum class Recurrence(val label: String) {
    DAILY("Diária"),
    WEEKLY("Semanal"),
    BIWEEKLY("Quinzenal"),
    MONTHLY("Mensal"),
    YEARLY("Anual"),
}

data class Task(
    val id: Long,
    val title: String,
    /** Ordem na lista (menor = mais acima = mais importante). */
    val position: Int,
    /** Prazo opcional, em milissegundos desde 1970 (System.currentTimeMillis). */
    val deadline: Long? = null,
    val done: Boolean = false,
    val completedAt: Long? = null,
    /** Repetição (exige prazo). Ao concluir, o prazo avança para a próxima data. */
    val recurrence: Recurrence? = null,
    /** Dia do mês original, para "todo dia 31" cair no último dia de meses curtos. */
    val anchorDay: Int? = null,
    /**
     * Aparece na lista só a partir de [leadDays] dias antes do prazo. Vale sempre para
     * recorrentes; para as demais, só com [hideUntilLead] ligado.
     */
    val leadDays: Int = DEFAULT_LEAD_DAYS,
    /**
     * Tarefa não recorrente que só aparece perto do prazo. Campo separado porque as tarefas
     * antigas já têm leadDays = 7 gravado e devem continuar aparecendo sempre.
     */
    val hideUntilLead: Boolean = false,
    /** Tarefa condicional: só aparece depois que a tarefa com este id for concluída. */
    val dependsOn: Long? = null,
    /**
     * Prazo sem horário escolhido: [deadline] fica em 23:59 daquele dia (assim alerta,
     * ordem e versões antigas continuam funcionando) e a tela mostra só a data.
     */
    val allDay: Boolean = false,
    /** Categoria (uma por tarefa); null = sem categoria. */
    val categoryId: Long? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("position", position)
        if (deadline != null) put("deadline", deadline)
        put("done", done)
        if (completedAt != null) put("completedAt", completedAt)
        if (recurrence != null) put("recurrence", recurrence.name)
        if (anchorDay != null) put("anchorDay", anchorDay)
        put("leadDays", leadDays)
        if (dependsOn != null) put("dependsOn", dependsOn)
        if (allDay) put("allDay", true)
        if (categoryId != null) put("categoryId", categoryId)
        if (hideUntilLead) put("hideUntilLead", true)
    }

    companion object {
        const val DEFAULT_LEAD_DAYS = 7

        fun fromJson(o: JSONObject) = Task(
            id = o.getLong("id"),
            title = o.getString("title"),
            position = o.optInt("position", 0),
            deadline = if (o.has("deadline")) o.getLong("deadline") else null,
            done = o.optBoolean("done", false),
            completedAt = if (o.has("completedAt")) o.getLong("completedAt") else null,
            recurrence = o.optString("recurrence").takeIf { it.isNotEmpty() }
                ?.let { runCatching { Recurrence.valueOf(it) }.getOrNull() },
            anchorDay = if (o.has("anchorDay")) o.getInt("anchorDay") else null,
            leadDays = o.optInt("leadDays", DEFAULT_LEAD_DAYS),
            dependsOn = if (o.has("dependsOn")) o.getLong("dependsOn") else null,
            allDay = o.optBoolean("allDay", false),
            categoryId = if (o.has("categoryId")) o.getLong("categoryId") else null,
            hideUntilLead = o.optBoolean("hideUntilLead", false),
        )

        /**
         * Versão 1.0 tinha prioridades Alta/Média/Baixa. Usado só para converter a ordem
         * antiga numa lista única (Alta primeiro).
         */
        fun legacyRank(o: JSONObject): Int = when (o.optString("priority")) {
            "ALTA" -> 0
            "MEDIA" -> 1
            "BAIXA" -> 2
            else -> 0
        }
    }
}

private const val HOUR_MS = 3_600_000L

/** Vermelha: tem prazo e falta menos que [alertHours] horas (ou já passou). */
fun Task.isUrgent(now: Long, alertHours: Int): Boolean =
    deadline != null && deadline - now < alertHours * HOUR_MS

fun Task.isOverdue(now: Long): Boolean = deadline != null && deadline < now

/**
 * Quando a tarefa passa a aparecer na lista: à meia-noite de [Task.leadDays] dias antes
 * do prazo, para recorrentes e para as que pedem isso ([Task.hideUntilLead]);
 * as demais aparecem sempre (null).
 */
fun Task.visibleFrom(zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (deadline == null || (recurrence == null && !hideUntilLead)) return null
    val day = Instant.ofEpochMilli(deadline).atZone(zone).toLocalDate().minusDays(leadDays.toLong())
    return day.atStartOfDay(zone).toInstant().toEpochMilli()
}

/** A tarefa de que esta depende ainda não foi concluída (se foi excluída, libera). */
fun Task.isBlocked(byId: Map<Long, Task>): Boolean =
    dependsOn?.let { byId[it]?.done == false } ?: false

fun Task.isVisible(now: Long, byId: Map<Long, Task>): Boolean =
    !isBlocked(byId) && (visibleFrom()?.let { now >= it } ?: true)

/**
 * Tarefas que podem ser escolhidas como "Depende de" para [self]: pendentes, não
 * recorrentes, e que não dependam (direta ou indiretamente) de [self] — evita ciclos.
 */
fun List<Task>.dependencyCandidates(self: Long?): List<Task> {
    val byId = associateBy { it.id }
    fun dependsOnSelf(t: Task): Boolean {
        var cur: Task? = t
        val seen = mutableSetOf<Long>()
        while (cur != null && seen.add(cur.id)) {
            if (cur.id == self) return true
            cur = cur.dependsOn?.let { byId[it] }
        }
        return false
    }
    return filter { !it.done && it.recurrence == null && it.id != self && (self == null || !dependsOnSelf(it)) }
        .sortedBy { it.position }
}

/** Próximo prazo de uma tarefa recorrente, sempre no futuro. */
fun Task.nextOccurrence(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val rule = recurrence ?: return null
    val start = deadline ?: return null
    var dt = Instant.ofEpochMilli(start).atZone(zone)
    val anchor = anchorDay ?: dt.dayOfMonth
    do {
        dt = when (rule) {
            Recurrence.DAILY -> dt.plusDays(1)
            Recurrence.WEEKLY -> dt.plusWeeks(1)
            Recurrence.BIWEEKLY -> dt.plusWeeks(2)
            Recurrence.MONTHLY -> dt.plusMonths(1).let {
                it.withDayOfMonth(minOf(anchor, it.toLocalDate().lengthOfMonth()))
            }
            Recurrence.YEARLY -> dt.plusYears(1)
        }
    } while (dt.toInstant().toEpochMilli() <= now)
    return dt.toInstant().toEpochMilli()
}

/**
 * Tarefas pendentes visíveis, na ordem de exibição:
 * primeiro as vermelhas (prazo mais próximo primeiro), depois as demais na ordem arrastada.
 */
fun List<Task>.displayOrder(now: Long, alertHours: Int): List<Task> {
    val byId = associateBy { it.id }
    val visible = filter { !it.done && it.isVisible(now, byId) }
    val (urgent, normal) = visible.partition { it.isUrgent(now, alertHours) }
    return urgent.sortedBy { it.deadline } + normal.sortedBy { it.position }
}

/**
 * Em espera: tarefas que ainda não chegaram na data de aparecer (na ordem em que vão aparecer)
 * e condicionais aguardando outra tarefa.
 */
fun List<Task>.waiting(now: Long): List<Task> {
    val byId = associateBy { it.id }
    return filter { !it.done && !it.isVisible(now, byId) }
        .sortedWith(compareBy(nullsLast()) { it.visibleFrom() })
}

/**
 * Próximo instante em que a aparência de alguma tarefa muda por causa do tempo:
 * quando entra na faixa vermelha, quando vence, quando uma recorrente aparece,
 * ou meia-noite ("Amanhã" vira "Hoje"). null se nenhuma tarefa pendente tem prazo.
 */
fun nextDeadlineChange(tasks: List<Task>, alertHours: Int, now: Long, nextMidnight: Long): Long? {
    val pending = tasks.filter { !it.done && it.deadline != null }
    if (pending.isEmpty()) return null
    val candidates = pending.flatMap { t ->
        listOfNotNull(t.deadline!! - alertHours * HOUR_MS, t.deadline, t.visibleFrom())
    }.filter { it > now }
    return (candidates + nextMidnight).min()
}
