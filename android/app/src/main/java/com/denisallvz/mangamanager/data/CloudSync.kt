package com.denisallvz.mangamanager.data

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Sincroniza a biblioteca entre os aparelhos da mesma conta Google.
 *
 * Cada obra é um documento em users/{uid}/library/{mangaId} com a lista de capítulos,
 * o que já foi lido (e quando) e onde parou. Os arquivos baixados ficam só no aparelho.
 *
 * Conflito: se este aparelho não mudou nada desde a última sincronização, o que vem da nuvem
 * substitui (assim "marcar como não lido" num aparelho vale no outro). Se os dois mudaram,
 * junta: lido em qualquer um = lido, e vale o progresso mais recente.
 *
 * Plano grátis: só escreve quando a leitura muda de verdade; o progresso de página no máximo
 * a cada 60 s por obra.
 */
object CloudSync {
    private const val TAG = "CloudSync"
    private const val PROGRESS_EVERY_MS = 60_000L

    private var context: Context? = null
    private var uid: String? = null
    private var listener: ListenerRegistration? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pending = mutableMapOf<String, Job>()

    private val db get() = FirebaseFirestore.getInstance()
    private val prefs get() = context!!.getSharedPreferences("cloud_sync", Context.MODE_PRIVATE)
    private fun col(u: String) = db.collection("users").document(u).collection("library")

    fun init(context: Context) { this.context = context.applicationContext }

    /** Entrou com o Google: baixa a biblioteca da conta e passa a acompanhar. */
    fun start(userId: String) {
        if (uid == userId && listener != null) return
        stop()
        // Outra conta neste aparelho: esquece o que foi sincronizado com a anterior.
        if (prefs.getString("uid", null) != userId) prefs.edit().clear().putString("uid", userId).apply()
        uid = userId
        listener = col(userId).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "biblioteca da nuvem", e); return@addSnapshotListener }
            snap?.documentChanges?.forEach { change -> runCatching { applyRemote(change.document) }
                .onFailure { Log.w(TAG, "aplicar ${change.document.id}", it) } }
            // Obras locais que a nuvem ainda não tem sobem agora.
            if (snap != null && !prefs.getBoolean("firstPush", false)) {
                prefs.edit().putBoolean("firstPush", true).apply()
                Library.mangas.value.forEach { push(it, force = true) }
            }
        }
    }

    fun stop() {
        listener?.remove(); listener = null; uid = null
        pending.values.forEach { it.cancel() }; pending.clear()
    }

    // ------------------------------------------------------------ marcas de mudança

    private fun readFp(m: Manga) = buildString {
        append(m.title).append('|').append(m.chapters.size).append('|')
        m.chapters.forEach { if (it.read) append(it.id.take(8)) }
    }.hashCode().toString()

    private fun progressFp(m: Manga) = m.continueChapter?.let { "${it.id}:${it.lastPage}" }.orEmpty()

    private fun dirty(m: Manga) = prefs.getString("fp.${m.id}", null) != readFp(m)

    private fun remember(m: Manga) {
        prefs.edit().putString("fp.${m.id}", readFp(m)).putString("pg.${m.id}", progressFp(m)).apply()
    }

    // ------------------------------------------------------------ envio

    /** Chamado quando a biblioteca local muda (já com o intervalo de 3 s). */
    fun onLocalChange(now: List<Manga>, before: List<Manga>?) {
        if (uid == null) return
        now.forEach { push(it) }
        val ids = now.map { it.id }.toSet()
        before?.filter { it.id !in ids }?.forEach { removed ->
            val u = uid ?: return@forEach
            col(u).document(removed.id).set(mapOf("deleted" to true, "updatedAt" to System.currentTimeMillis()))
            prefs.edit().remove("fp.${removed.id}").remove("pg.${removed.id}").apply()
        }
    }

    private fun push(m: Manga, force: Boolean = false) {
        val u = uid ?: return
        val readChanged = dirty(m)
        val progressChanged = prefs.getString("pg.${m.id}", null) != progressFp(m)
        if (!force && !readChanged && !progressChanged) return
        val last = prefs.getLong("at.${m.id}", 0)
        val wait = PROGRESS_EVERY_MS - (System.currentTimeMillis() - last)
        if (!force && !readChanged && wait > 0) {
            // Só mudou a página: manda depois, no máximo uma vez por minuto.
            if (pending[m.id]?.isActive != true) pending[m.id] = scope.launch {
                delay(wait); Library.manga(m.id)?.let { push(it, force = true) }
            }
            return
        }
        pending.remove(m.id)?.cancel()
        val now = System.currentTimeMillis()
        val read = m.chapters.filter { it.read }.associate { it.id to it.readAt }
        val progress = m.chapters.filter { !it.read && it.readAt > 0 }.sortedByDescending { it.readAt }.take(20)
            .associate { it.id to listOf(it.lastPage, it.readAt) }
        col(u).document(m.id).set(mapOf(
            "url" to m.url, "title" to m.title, "cover" to m.coverUrl, "description" to m.description.take(1500),
            "source" to m.source, "addedAt" to m.addedAt, "lastReadAt" to m.lastReadAt,
            "readingMode" to (m.readingMode?.name ?: ""), "checkUpdates" to m.checkUpdates,
            "chapters" to m.chapters.map { mapOf("u" to it.url, "t" to it.title) },
            "read" to read, "progress" to progress, "deleted" to false, "updatedAt" to now,
        )).addOnFailureListener { Log.w(TAG, "enviar ${m.title}", it) }
        prefs.edit().putLong("at.${m.id}", now).apply()
        remember(m)
    }

    // ------------------------------------------------------------ recebimento

    private fun applyRemote(d: DocumentSnapshot) {
        val local = Library.manga(d.id)
        val updatedAt = d.getLong("updatedAt") ?: 0
        if (updatedAt <= prefs.getLong("at.${d.id}", 0)) return // é o que este aparelho mesmo mandou
        if (d.getBoolean("deleted") == true) {
            // Removida em outro aparelho: tira daqui também, a não ser que tenha capítulos baixados.
            if (local != null && !dirty(local) && local.downloadedCount == 0) Library.remove(local.id)
            return
        }
        val url = d.getString("url") ?: return
        val remoteChapters = (d.get("chapters") as? List<*>).orEmpty().mapNotNull { v ->
            val c = v as? Map<*, *> ?: return@mapNotNull null
            Chapter(url = c["u"] as? String ?: return@mapNotNull null, title = c["t"] as? String ?: "")
        }
        val read = (d.get("read") as? Map<*, *>).orEmpty().entries
            .associate { (k, v) -> k.toString() to ((v as? Number)?.toLong() ?: 0L) }
        val progress = (d.get("progress") as? Map<*, *>).orEmpty().entries.associate { (k, v) ->
            val list = v as? List<*>
            k.toString() to (((list?.getOrNull(0) as? Number)?.toInt() ?: 0) to ((list?.getOrNull(1) as? Number)?.toLong() ?: 0L))
        }
        val base = local ?: Manga(url = url, title = d.getString("title").orEmpty(), coverUrl = d.getString("cover").orEmpty(),
            description = d.getString("description").orEmpty(), source = d.getString("source").orEmpty(),
            addedAt = d.getLong("addedAt") ?: System.currentTimeMillis(),
            readingMode = ReadingMode.of(d.getString("readingMode")), checkUpdates = d.getBoolean("checkUpdates") ?: true)
        val union = local != null && dirty(local)
        val chapters = if (base.chapters.size >= remoteChapters.size) base.chapters
            else Library.mergeChapters(base.chapters, remoteChapters, markNew = false).first
        val merged = base.copy(
            lastReadAt = maxOf(base.lastReadAt, d.getLong("lastReadAt") ?: 0),
            chapters = chapters.map { c ->
                val remoteRead = read[c.id]
                val p = progress[c.id]
                val isRead = if (union) c.read || remoteRead != null else remoteRead != null
                val remoteAt = remoteRead ?: p?.second ?: 0
                c.copy(read = isRead, isNew = c.isNew && !isRead,
                    readAt = if (union) maxOf(c.readAt, remoteAt) else if (remoteAt > 0) remoteAt else if (isRead) c.readAt else 0,
                    lastPage = if (p != null && (!union || p.second >= c.readAt)) p.first else if (union) c.lastPage else 0)
            },
        )
        if (local == null) Library.upsert(merged) else Library.update(merged.id) { merged }
        prefs.edit().putLong("at.${d.id}", updatedAt).apply()
        if (union) Library.manga(merged.id)?.let { push(it, force = true) } else remember(merged)
        if (local == null) scope.launch(Dispatchers.IO) { runCatching { Updater.fetchCover(merged) } }
    }
}
