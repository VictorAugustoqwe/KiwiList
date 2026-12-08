package com.kiwilist.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.kiwilist.BuildConfig
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

/** O que vem da nuvem de uma vez: tarefas + dados do cabeçalho da lista. */
data class RemoteList(val tasks: List<Task>, val alertHours: Int?, val categories: List<Category>?)

/**
 * Espelha as tarefas no Firestore, em lists/{código}/tasks/{id}. As categorias e o alerta
 * ficam no próprio documento lists/{código} (as regras já permitem editá-lo).
 * Não há login: o código secreto (24 caracteres aleatórios) é o "endereço" da lista,
 * e as regras do Firestore não deixam ninguém listar os códigos existentes.
 */
object CloudSync {
    private const val APP_NAME = "kiwilist"
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // sem 0/O, 1/I
    const val CODE_LENGTH = 24

    val isConfigured: Boolean
        get() = BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank()

    @Synchronized
    private fun db(context: Context): FirebaseFirestore {
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }
            ?: FirebaseApp.initializeApp(
                context.applicationContext,
                FirebaseOptions.Builder()
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .build(),
                APP_NAME,
            )
        return FirebaseFirestore.getInstance(app)
    }

    fun newCode(): String {
        val random = SecureRandom()
        return String(CharArray(CODE_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
    }

    /** Aceita o código digitado com traços, espaços ou minúsculas. */
    fun normalize(input: String): String = input.uppercase().filter { it in ALPHABET }

    /** "ABCD-EFGH-..." para ler e digitar com facilidade. */
    fun pretty(code: String): String = code.chunked(4).joinToString("-")

    private fun listDoc(context: Context, code: String): DocumentReference =
        db(context).collection("lists").document(code)

    private fun tasksCol(context: Context, code: String): CollectionReference =
        listDoc(context, code).collection("tasks")

    /** Envia só o que mudou entre [old] e [new]. Fica na fila se estiver sem internet. */
    fun push(context: Context, code: String, old: List<Task>, new: List<Task>) {
        val col = tasksCol(context, code)
        val oldById = old.associateBy { it.id }
        val newIds = new.mapTo(HashSet()) { it.id }
        val ops = new.filter { oldById[it.id] != it }.map { t -> { b: WriteBatch -> b.set(col.document(t.id.toString()), t.toMap()) } } +
            old.filter { it.id !in newIds }.map { t -> { b: WriteBatch -> b.delete(col.document(t.id.toString())) } }
        commit(context, ops)
    }

    fun pushAlertHours(context: Context, code: String, hours: Int) {
        listDoc(context, code).set(mapOf("alertHours" to hours), SetOptions.merge())
    }

    fun pushCategories(context: Context, code: String, categories: List<Category>) {
        listDoc(context, code).set(mapOf("categories" to categories.map { it.toMap() }), SetOptions.merge())
    }

    /** Cria a lista na nuvem com todas as tarefas deste aparelho. */
    suspend fun uploadAll(
        context: Context,
        code: String,
        tasks: List<Task>,
        alertHours: Int,
        categories: List<Category>,
    ) {
        val col = tasksCol(context, code)
        val header = { b: WriteBatch ->
            b.set(
                listDoc(context, code),
                mapOf(
                    "alertHours" to alertHours,
                    "categories" to categories.map { it.toMap() },
                    "createdAt" to System.currentTimeMillis(),
                ),
            )
        }
        val ops = listOf(header) + tasks.map { t -> { b: WriteBatch -> b.set(col.document(t.id.toString()), t.toMap()) } }
        commit(context, ops).forEach { it.await() }
    }

    /** Busca a lista direto do servidor. null = código não existe. */
    suspend fun fetch(context: Context, code: String): RemoteList? {
        val header = listDoc(context, code).get(Source.SERVER).await()
        if (!header.exists()) return null
        val tasks = tasksCol(context, code).get(Source.SERVER).await().documents.mapNotNull { it.toTask() }
        return RemoteList(tasks, header.getLong("alertHours")?.toInt(), header.categories())
    }

    /** null = a lista ainda não tem o campo (criada por uma versão antiga). */
    private fun DocumentSnapshot.categories(): List<Category>? =
        (get("categories") as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(Category::fromMap) }

    /** Espera as alterações feitas sem internet chegarem ao servidor. */
    suspend fun flush(context: Context) {
        db(context).waitForPendingWrites().await()
    }

    /**
     * Escuta mudanças vindas de outros aparelhos. Ignora os eventos que ainda contêm
     * escritas locais não confirmadas (o app já mostra esse estado).
     */
    fun listen(
        context: Context,
        code: String,
        onTasks: (tasks: List<Task>, fromCache: Boolean) -> Unit,
        onHeader: (alertHours: Int?, categories: List<Category>?) -> Unit,
    ): List<ListenerRegistration> = listOf(
        tasksCol(context, code).addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
            if (error != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
            onTasks(snap.documents.mapNotNull { it.toTask() }, snap.metadata.isFromCache)
        },
        listDoc(context, code).addSnapshotListener { snap, error ->
            if (error != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
            onHeader(snap.getLong("alertHours")?.toInt(), snap.categories())
        },
    )

    /** O Firestore aceita no máximo 500 operações por lote. */
    private fun commit(
        context: Context,
        ops: List<(WriteBatch) -> Any>,
    ): List<com.google.android.gms.tasks.Task<Void>> =
        ops.chunked(450).map { chunk ->
            db(context).batch().apply { chunk.forEach { it(this) } }.commit()
        }

    private fun Task.toMap(): Map<String, Any?> = mapOf(
        "id" to id,
        "title" to title,
        "position" to position,
        "deadline" to deadline,
        "done" to done,
        "completedAt" to completedAt,
        "recurrence" to recurrence?.name,
        "anchorDay" to anchorDay,
        "leadDays" to leadDays,
        "dependsOn" to dependsOn,
        "allDay" to allDay,
        "categoryId" to categoryId,
        "hideUntilLead" to hideUntilLead,
    )

    private fun DocumentSnapshot.toTask(): Task? {
        val id = getLong("id") ?: this.id.toLongOrNull() ?: return null
        return Task(
            id = id,
            title = getString("title") ?: return null,
            position = getLong("position")?.toInt() ?: 0,
            deadline = getLong("deadline"),
            done = getBoolean("done") ?: false,
            completedAt = getLong("completedAt"),
            recurrence = getString("recurrence")?.let { runCatching { Recurrence.valueOf(it) }.getOrNull() },
            anchorDay = getLong("anchorDay")?.toInt(),
            leadDays = getLong("leadDays")?.toInt() ?: Task.DEFAULT_LEAD_DAYS,
            dependsOn = getLong("dependsOn"),
            allDay = getBoolean("allDay") ?: false,
            categoryId = getLong("categoryId"),
            hideUntilLead = getBoolean("hideUntilLead") ?: false,
        )
    }
}
