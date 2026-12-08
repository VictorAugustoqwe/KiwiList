package com.kiwilist.data

import android.content.Context
import android.util.AtomicFile
import com.kiwilist.widget.WidgetRefresher
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File

/**
 * Fonte única das tarefas, usada pelo app e pelo widget.
 * As tarefas ficam num arquivo JSON no armazenamento interno do app;
 * a configuração do alerta fica nas SharedPreferences.
 */
class TaskRepository private constructor(private val context: Context) {

    private val file = AtomicFile(File(context.filesDir, "tasks.json"))
    private val categoriesFile = AtomicFile(File(context.filesDir, "categories.json"))
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var loaded = false

    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()

    /** Categorias, na ordem dos blocos da visão "Por categoria". */
    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    /** Quantas horas antes do prazo a tarefa fica vermelha. */
    private val _alertHours = MutableStateFlow(prefs.getInt(KEY_ALERT_HOURS, DEFAULT_ALERT_HOURS))
    val alertHours: StateFlow<Int> = _alertHours.asStateFlow()

    /** Código secreto da sincronização com o PC; null = desligada. */
    private val _syncCode = MutableStateFlow(prefs.getString(KEY_SYNC_CODE, null))
    val syncCode: StateFlow<String?> = _syncCode.asStateFlow()

    /** Visão do app: false = "Todas", true = "Por categoria". Fica só neste aparelho. */
    private val _byCategory = MutableStateFlow(prefs.getBoolean(KEY_VIEW_BY_CATEGORY, false))
    val byCategory: StateFlow<Boolean> = _byCategory.asStateFlow()

    fun setByCategory(value: Boolean) {
        _byCategory.value = value
        prefs.edit().putBoolean(KEY_VIEW_BY_CATEGORY, value).apply()
    }

    /** Visão do widget (independente da do app); trocada pelo botão no topo do widget. */
    private val _widgetByCategory = MutableStateFlow(prefs.getBoolean(KEY_WIDGET_BY_CATEGORY, false))
    val widgetByCategory: StateFlow<Boolean> = _widgetByCategory.asStateFlow()

    suspend fun toggleWidgetView() {
        _widgetByCategory.value = !_widgetByCategory.value
        prefs.edit().putBoolean(KEY_WIDGET_BY_CATEGORY, _widgetByCategory.value).apply()
        WidgetRefresher.refresh(context)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listeners: List<ListenerRegistration> = emptyList()

    suspend fun ensureLoaded() {
        mutex.withLock { loadIfNeeded() }
    }

    suspend fun setAlertHours(hours: Int) {
        _alertHours.value = hours
        prefs.edit().putInt(KEY_ALERT_HOURS, hours).apply()
        activeCode()?.let { CloudSync.pushAlertHours(context, it, hours) }
        WidgetRefresher.refresh(context)
    }

    // ---------- Sincronização ----------

    private fun activeCode(): String? = _syncCode.value?.takeIf { CloudSync.isConfigured }

    /** Cria um código novo e envia todas as tarefas deste aparelho para a nuvem. */
    suspend fun createSync() {
        ensureLoaded()
        val code = CloudSync.newCode()
        // Sem internet o envio fica na fila; com internet, erros (ex.: regras) aparecem aqui.
        withTimeoutOrNull(15_000) {
            CloudSync.uploadAll(context, code, _tasks.value, _alertHours.value, _categories.value)
        }
        saveCode(code)
    }

    /**
     * Conecta a um código existente. As tarefas da nuvem substituem as deste aparelho.
     * Retorna false se o código não existe.
     */
    suspend fun joinSync(input: String): Boolean {
        val code = CloudSync.normalize(input)
        if (code.length != CloudSync.CODE_LENGTH) return false
        ensureLoaded()
        val remote = CloudSync.fetch(context, code) ?: return false
        applyRemoteList(remote)
        saveCode(code)
        return true
    }

    fun stopSync() {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        _syncCode.value = null
        prefs.edit().remove(KEY_SYNC_CODE).apply()
        SyncWorker.cancel(context)
    }

    /** Busca a versão do servidor agora (usado pela atualização em segundo plano). */
    suspend fun pullNow() {
        val code = activeCode() ?: return
        ensureLoaded()
        withTimeoutOrNull(20_000) { CloudSync.flush(context) }
        val remote = CloudSync.fetch(context, code) ?: return
        applyRemoteList(remote)
    }

    private suspend fun applyRemoteList(remote: RemoteList) {
        remote.alertHours?.let { applyRemoteAlertHours(it) }
        remote.categories?.let { applyRemoteCategories(it) }
        applyRemote(remote.tasks, fromCache = false)
    }

    private fun saveCode(code: String) {
        prefs.edit().putString(KEY_SYNC_CODE, code).apply()
        _syncCode.value = code
        startListening()
    }

    private fun startListening() {
        val code = activeCode() ?: return
        listeners.forEach { it.remove() }
        listeners = CloudSync.listen(
            context,
            code,
            onTasks = { list, fromCache -> scope.launch { applyRemote(list, fromCache) } },
            onHeader = { hours, categories ->
                scope.launch {
                    hours?.let { applyRemoteAlertHours(it) }
                    categories?.let { applyRemoteCategories(it) }
                }
            },
        )
        SyncWorker.schedule(context)
    }

    private suspend fun applyRemote(remote: List<Task>, fromCache: Boolean) {
        val changed = mutex.withLock {
            // Cache local vazio (ex.: logo após conectar) não deve apagar a lista.
            if (fromCache && remote.isEmpty() && _tasks.value.isNotEmpty()) return@withLock false
            if (remote.toSet() == _tasks.value.toSet()) return@withLock false
            val sorted = remote.sortedWith(compareBy({ it.done }, { it.position }))
            _tasks.value = sorted
            withContext(Dispatchers.IO) { write(sorted) }
            true
        }
        if (changed) WidgetRefresher.refresh(context)
    }

    private suspend fun applyRemoteCategories(remote: List<Category>) {
        val changed = mutex.withLock {
            if (remote.toSet() == _categories.value.toSet()) return@withLock false
            val sorted = remote.sortedBy { it.position }
            _categories.value = sorted
            withContext(Dispatchers.IO) { writeCategories(sorted) }
            true
        }
        if (changed) WidgetRefresher.refresh(context)
    }

    // ---------- Categorias ----------

    suspend fun addCategory(name: String, color: String) = modifyCategories { list ->
        val id = maxOf(System.currentTimeMillis() * 1000 + (0 until 1000).random(), (list.maxOfOrNull { it.id } ?: 0L) + 1)
        list + Category(id, name.trim(), color, (list.maxOfOrNull { it.position } ?: -1) + 1)
    }

    suspend fun editCategory(id: Long, name: String, color: String) = modifyCategories { list ->
        list.map { if (it.id == id) it.copy(name = name.trim(), color = color) else it }
    }

    /** Sobe (-1) ou desce (+1) o bloco da categoria. */
    suspend fun moveCategory(id: Long, delta: Int) = modifyCategories { list ->
        val ordered = list.sortedBy { it.position }.toMutableList()
        val from = ordered.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in ordered.indices) return@modifyCategories list
        ordered.add(to, ordered.removeAt(from))
        ordered.mapIndexed { i, c -> c.copy(position = i) }
    }

    /** Exclui a categoria; as tarefas dela passam para "Sem categoria" (nada é apagado). */
    suspend fun deleteCategory(id: Long) {
        modifyCategories { list -> list.filterNot { it.id == id } }
        modify { list -> list.map { if (it.categoryId == id) it.copy(categoryId = null) else it } }
    }

    private suspend fun modifyCategories(transform: (List<Category>) -> List<Category>) {
        mutex.withLock {
            loadIfNeeded()
            val updated = transform(_categories.value).sortedBy { it.position }
            _categories.value = updated
            withContext(Dispatchers.IO) { writeCategories(updated) }
            activeCode()?.let { CloudSync.pushCategories(context, it, updated) }
        }
        WidgetRefresher.refresh(context)
    }

    private suspend fun applyRemoteAlertHours(hours: Int) {
        if (hours <= 0 || hours == _alertHours.value) return
        _alertHours.value = hours
        prefs.edit().putInt(KEY_ALERT_HOURS, hours).apply()
        WidgetRefresher.refresh(context)
    }

    suspend fun add(
        title: String,
        deadline: Long?,
        recurrence: Recurrence?,
        leadDays: Int,
        hideUntilLead: Boolean,
        dependsOn: Long?,
        allDay: Boolean,
        categoryId: Long?,
    ) = modify { list ->
        val rule = recurrence.takeIf { deadline != null }
        list + Task(
            hideUntilLead = hideUntilLead && deadline != null && rule == null,
            id = nextId(list),
            title = title.trim(),
            position = nextPosition(list),
            deadline = deadline,
            recurrence = rule,
            anchorDay = deadline?.let { dayOfMonth(it) },
            leadDays = leadDays,
            // Condicional só vale para tarefas não recorrentes.
            dependsOn = dependsOn.takeIf { rule == null },
            allDay = allDay && deadline != null,
            categoryId = categoryId,
        )
    }

    suspend fun edit(
        id: Long,
        title: String,
        deadline: Long?,
        recurrence: Recurrence?,
        leadDays: Int,
        hideUntilLead: Boolean,
        dependsOn: Long?,
        allDay: Boolean,
        categoryId: Long?,
    ) = modify { list ->
        val rule = recurrence.takeIf { deadline != null }
        list.map {
            if (it.id != id) it
            else it.copy(
                hideUntilLead = hideUntilLead && deadline != null && rule == null,
                title = title.trim(),
                deadline = deadline,
                recurrence = rule,
                anchorDay = deadline?.let { d -> dayOfMonth(d) },
                leadDays = leadDays,
                dependsOn = dependsOn.takeIf { d -> rule == null && d != id },
                allDay = allDay && deadline != null,
                categoryId = categoryId,
            )
        }
    }

    suspend fun setDone(id: Long, done: Boolean) = modify { list ->
        val now = System.currentTimeMillis()
        val task = list.firstOrNull { it.id == id } ?: return@modify list
        when {
            // Recorrente: guarda uma cópia concluída e a tarefa pula para a próxima data.
            done && task.recurrence != null -> {
                val completedCopy = task.copy(
                    id = nextId(list),
                    done = true,
                    completedAt = now,
                    recurrence = null,
                    anchorDay = null,
                )
                val advanced = task.copy(
                    deadline = task.nextOccurrence(now),
                    position = nextPosition(list),
                )
                list.map { if (it.id == id) advanced else it } + completedCopy
            }

            done -> list.map { if (it.id == id) it.copy(done = true, completedAt = now) else it }

            else -> list.map {
                if (it.id == id) it.copy(done = false, completedAt = null, position = nextPosition(list)) else it
            }
        }
    }

    /**
     * Id baseado no relógio, para que celular e PC não criem o mesmo id ao mesmo tempo.
     * Fica abaixo de 2^53, o maior inteiro exato no JavaScript da página do PC.
     */
    private fun nextId(list: List<Task>): Long {
        val fromClock = System.currentTimeMillis() * 1000 + (0 until 1000).random()
        return maxOf(fromClock, (list.maxOfOrNull { it.id } ?: 0L) + 1)
    }

    private fun dayOfMonth(millis: Long): Int =
        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).dayOfMonth

    /** Exclui a tarefa; as que dependiam dela são liberadas. */
    suspend fun delete(id: Long) = modify { list ->
        list.filterNot { it.id == id }
            .map { if (it.dependsOn == id) it.copy(dependsOn = null) else it }
    }

    suspend fun clearCompleted() = modify { list -> list.filterNot { it.done } }

    /** Salva a nova ordem depois de arrastar. */
    suspend fun reorder(orderedIds: List<Long>) = modify { list ->
        val index = orderedIds.withIndex().associate { (i, id) -> id to i }
        list.map { task -> index[task.id]?.let { task.copy(position = it) } ?: task }
    }

    private fun nextPosition(list: List<Task>): Int =
        (list.filter { !it.done }.maxOfOrNull { it.position } ?: -1) + 1

    private suspend fun modify(transform: (List<Task>) -> List<Task>) {
        mutex.withLock {
            loadIfNeeded()
            val old = _tasks.value
            val updated = transform(old)
            _tasks.value = updated
            withContext(Dispatchers.IO) { write(updated) }
            activeCode()?.let { CloudSync.push(context, it, old, updated) }
        }
        // Atualiza o widget da tela inicial sempre que algo muda.
        WidgetRefresher.refresh(context)
    }

    private suspend fun loadIfNeeded() {
        if (loaded) return
        _tasks.value = withContext(Dispatchers.IO) { read() }
        _categories.value = withContext(Dispatchers.IO) { readCategories() }
        loaded = true
        startListening()
    }

    private fun read(): List<Task> = try {
        if (!file.baseFile.exists()) {
            emptyList()
        } else {
            val array = JSONArray(String(file.readFully(), Charsets.UTF_8))
            val objects = List(array.length()) { array.getJSONObject(it) }
            // Converte a ordem da versão 1.0 (por prioridade) numa lista única.
            objects
                .map { Task.legacyRank(it) to Task.fromJson(it) }
                .sortedWith(compareBy({ it.first }, { it.second.position }))
                .mapIndexed { i, (_, task) -> task.copy(position = i) }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun readCategories(): List<Category> = try {
        if (!categoriesFile.baseFile.exists()) emptyList()
        else {
            val array = JSONArray(String(categoriesFile.readFully(), Charsets.UTF_8))
            List(array.length()) { Category.fromJson(array.getJSONObject(it)) }.sortedBy { it.position }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeCategories(list: List<Category>) {
        val json = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        val out = categoriesFile.startWrite()
        try {
            out.write(json.toByteArray(Charsets.UTF_8))
            categoriesFile.finishWrite(out)
        } catch (e: Exception) {
            categoriesFile.failWrite(out)
        }
    }

    private fun write(list: List<Task>) {
        val json = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        val out = file.startWrite()
        try {
            out.write(json.toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    companion object {
        const val DEFAULT_ALERT_HOURS = 24
        private const val KEY_ALERT_HOURS = "alert_hours"
        private const val KEY_SYNC_CODE = "sync_code"
        private const val KEY_VIEW_BY_CATEGORY = "view_by_category"
        private const val KEY_WIDGET_BY_CATEGORY = "widget_by_category"

        @Volatile
        private var instance: TaskRepository? = null

        fun get(context: Context): TaskRepository =
            instance ?: synchronized(this) {
                instance ?: TaskRepository(context.applicationContext).also { instance = it }
            }
    }
}
