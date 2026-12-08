package com.kiwilist.data

import org.json.JSONObject

/** Categoria de tarefas. [position] é a ordem dos blocos na visão "Por categoria". */
data class Category(
    val id: Long,
    val name: String,
    /** Cor no formato "#RRGGBB" (o mesmo usado pela página do PC). */
    val color: String,
    val position: Int,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("color", color)
        put("position", position)
    }

    fun toMap(): Map<String, Any> = mapOf("id" to id, "name" to name, "color" to color, "position" to position)

    companion object {
        /** Cores oferecidas ao criar/editar uma categoria. */
        val PALETTE = listOf(
            "#E53935", "#FB8C00", "#F9A825", "#43A047", "#00897B",
            "#1E88E5", "#3949AB", "#8E24AA", "#D81B60", "#6D4C41", "#546E7A",
        )

        fun fromJson(o: JSONObject) = Category(
            id = o.getLong("id"),
            name = o.getString("name"),
            color = o.optString("color", PALETTE[0]),
            position = o.optInt("position", 0),
        )

        fun fromMap(m: Map<*, *>): Category? {
            val id = (m["id"] as? Number)?.toLong() ?: return null
            val name = m["name"] as? String ?: return null
            return Category(
                id = id,
                name = name,
                color = m["color"] as? String ?: PALETTE[0],
                position = (m["position"] as? Number)?.toInt() ?: 0,
            )
        }
    }
}

/** Um bloco da visão "Por categoria"; [category] null = "Sem categoria". */
data class CategoryGroup(val category: Category?, val tasks: List<Task>)

/**
 * Visão "Por categoria": as vermelhas ficam numa seção à parte; as demais são agrupadas
 * na ordem dos blocos escolhida pelo usuário, mantendo a ordem relativa entre elas.
 * Blocos vazios não aparecem. [ordered] já vem na ordem de exibição (displayOrder).
 */
fun groupByCategory(
    ordered: List<Task>,
    categories: List<Category>,
    isUrgent: (Task) -> Boolean,
): Pair<List<Task>, List<CategoryGroup>> {
    val (urgent, normal) = ordered.partition(isUrgent)
    val known = categories.mapTo(HashSet()) { it.id }
    val groups = categories.sortedBy { it.position }.map { c ->
        CategoryGroup(c, normal.filter { it.categoryId == c.id })
    } + CategoryGroup(null, normal.filter { it.categoryId == null || it.categoryId !in known })
    return urgent to groups.filter { it.tasks.isNotEmpty() }
}

/**
 * Depois de arrastar dentro de um bloco: as tarefas do bloco continuam ocupando as
 * mesmas "vagas" da ordem global, só que na nova ordem. Assim a visão "Todas" respeita
 * o que foi arrumado na visão por categoria, sem mexer nas outras categorias.
 */
fun reorderWithinGroup(globalIds: List<Long>, groupNewOrder: List<Long>): List<Long> {
    val inGroup = groupNewOrder.toHashSet()
    val next = groupNewOrder.iterator()
    return globalIds.map { if (it in inGroup && next.hasNext()) next.next() else it }
}
