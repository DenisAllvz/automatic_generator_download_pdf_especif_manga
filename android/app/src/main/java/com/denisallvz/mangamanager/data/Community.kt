package com.denisallvz.mangamanager.data

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.ClearCredentialStateRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.debounce

/**
 * Comunidade de amigos (Firebase, plano grátis).
 *
 * Regra de ouro: só circula informação sobre as obras (link, nome, capa, capítulo, notas,
 * comentários), nunca as páginas. Cada amigo baixa ou lê do site com o próprio app.
 *
 * Estrutura no Firestore:
 *  users/{uid}                   perfil, grupo, estrelas e o que está lendo
 *  groups/{código}               nome, dono e membros (o código de convite é o próprio id)
 *  groups/{código}/shares        recomendações de obras
 *  groups/{código}/ratings       notas (obra ou capítulo), uma por pessoa
 *  groups/{código}/comments      comentários por capítulo
 */
object Community {
    data class ReadingItem(
        val mangaId: String, val title: String, val url: String, val cover: String,
        val chapter: String, val chapterIndex: Int, val total: Int, val updatedAt: Long,
    )

    /** Obra na biblioteca de alguém (o que aparece no perfil). */
    data class LibItem(val mangaId: String, val title: String, val url: String, val cover: String, val read: Int, val total: Int)

    data class Profile(
        val uid: String, val name: String, val photo: String, val groupId: String,
        val stars: Int, val shareReading: Boolean, val reading: List<ReadingItem>, val updatedAt: Long,
        val weekStars: Int = 0, val library: List<LibItem> = emptyList(),
    )

    data class Group(val id: String, val name: String, val owner: String, val members: List<String>)

    data class Share(
        val id: String, val uid: String, val name: String, val photo: String,
        val mangaUrl: String, val title: String, val cover: String, val note: String, val createdAt: Long,
        /** Para quem foi. Vazio = o grupo todo. */
        val to: List<String> = emptyList(),
    ) {
        fun visibleTo(uid: String?) = to.isEmpty() || uid == this.uid || uid in to
    }

    data class Rating(val uid: String, val mangaId: String, val chapterId: String, val stars: Int)

    /** Aviso do grupo: read, add, rate, share, comment, stars (marco de estrelas), done (terminou a obra). */
    data class Event(
        val id: String, val uid: String, val name: String, val photo: String, val type: String,
        val mangaId: String, val mangaUrl: String, val title: String, val cover: String,
        val chapter: String, val count: Int, val stars: Int, val text: String, val createdAt: Long,
        val chapterId: String = "", val to: List<String> = emptyList(),
    ) {
        /** Obras compartilhadas e comentários: o que notifica no modo "só o importante". */
        val important get() = type in setOf("share", "comment")
        fun visibleTo(uid: String?) = to.isEmpty() || uid == this.uid || uid in to
    }

    data class Comment(
        val id: String, val uid: String, val name: String, val photo: String,
        val mangaId: String, val chapterId: String, val chapterTitle: String, val text: String, val createdAt: Long,
    )

    private const val TAG = "Community"
    private var appContext: Context? = null

    /** Falso quando o APK foi gerado sem o google-services.json do Firebase. */
    var available = false
        private set

    private val _user = MutableStateFlow<FirebaseUser?>(null)
    val user: StateFlow<FirebaseUser?> = _user.asStateFlow()
    private val _me = MutableStateFlow<Profile?>(null)
    val me: StateFlow<Profile?> = _me.asStateFlow()
    private val _group = MutableStateFlow<Group?>(null)
    val group: StateFlow<Group?> = _group.asStateFlow()
    private val _members = MutableStateFlow<List<Profile>>(emptyList())
    val members: StateFlow<List<Profile>> = _members.asStateFlow()
    private val _shares = MutableStateFlow<List<Share>>(emptyList())
    val shares: StateFlow<List<Share>> = _shares.asStateFlow()
    private val _ratings = MutableStateFlow<List<Rating>>(emptyList())
    val ratings: StateFlow<List<Rating>> = _ratings.asStateFlow()
    private val _events = MutableStateFlow<List<Event>>(emptyList())
    val events: StateFlow<List<Event>> = _events.asStateFlow()
    /** Último problema de acesso ao Firebase (ex.: regras antigas), para mostrar na aba Amigos. */
    private val _problem = MutableStateFlow("")
    val problem: StateFlow<String> = _problem.asStateFlow()
    /** Quando abri os avisos pela última vez (para o contador na aba). */
    private val _seenAt = MutableStateFlow(0L)
    val seenAt: StateFlow<Long> = _seenAt.asStateFlow()

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private val prefs get() = appContext!!.getSharedPreferences("community", Context.MODE_PRIVATE)

    /** 0 = nenhuma notificação, 1 = só o importante, 2 = tudo. */
    var notifyLevel: Int
        get() = prefs.getInt("notifyLevel", 1)
        set(v) { prefs.edit().putInt("notifyLevel", v).apply() }

    fun markSeen() {
        val now = System.currentTimeMillis()
        _seenAt.value = now
        prefs.edit().putLong("seenAt", now).apply()
    }

    private fun report(what: String, e: Exception) {
        Log.w(TAG, what, e)
        val denied = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code ==
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
        _problem.value = if (denied) "O Firebase recusou o acesso a \"$what\". As regras do Firestore precisam ser atualizadas."
            else "Falha ao carregar \"$what\": ${e.message}"
    }

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    private var meListener: ListenerRegistration? = null
    private var groupListeners: List<ListenerRegistration> = emptyList()
    private var listenedGroup: String? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        available = runCatching {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
        if (!available) return
        _seenAt.value = prefs.getLong("seenAt", 0)
        CloudSync.init(context)
        auth.addAuthStateListener { a -> onUser(a.currentUser) }
        watchLibrary()
    }

    private fun onUser(u: FirebaseUser?) {
        _user.value = u
        meListener?.remove(); meListener = null
        stopGroup()
        _me.value = null
        if (u == null) { CloudSync.stop(); return }
        CloudSync.start(u.uid)
        // Garante o perfil com nome e foto da conta Google.
        db.collection("users").document(u.uid).set(mapOf(
            "name" to (u.displayName ?: "Sem nome"), "photo" to (u.photoUrl?.toString() ?: ""),
            "stars" to starsEarned(), "updatedAt" to System.currentTimeMillis(),
        ), SetOptions.merge())
        meListener = db.collection("users").document(u.uid).addSnapshotListener { snap, err ->
            if (err != null) { Log.w(TAG, "perfil", err); return@addSnapshotListener }
            val p = snap?.takeIf { it.exists() }?.let(::profileOf)
            _me.value = p
            val gid = p?.groupId.orEmpty()
            if (gid != listenedGroup) { stopGroup(); if (gid.isNotBlank()) listenGroup(gid) }
        }
        publishProgress(force = true)
    }

    private fun stopGroup() {
        groupListeners.forEach { it.remove() }
        memberListeners.values.forEach { it.remove() }
        groupListeners = emptyList(); memberListeners = emptyMap(); memberProfiles.clear(); listenedGroup = null
        _group.value = null; _members.value = emptyList(); _shares.value = emptyList(); _ratings.value = emptyList()
        _events.value = emptyList(); _problem.value = ""
    }

    // Cada membro é lido pelo próprio documento (users/{uid}), sem consulta: funciona com regras simples.
    private var memberListeners: Map<String, ListenerRegistration> = emptyMap()
    private val memberProfiles = mutableMapOf<String, Profile>()

    private fun syncMembers(uids: List<String>) {
        val wanted = uids.toSet()
        (memberListeners.keys - wanted).forEach { memberListeners[it]?.remove(); memberProfiles.remove(it) }
        memberListeners = memberListeners.filterKeys { it in wanted } + (wanted - memberListeners.keys).associateWith { uid ->
            db.collection("users").document(uid).addSnapshotListener { s, e ->
                if (e != null) { report("perfil de um membro", e); return@addSnapshotListener }
                if (s == null || !s.exists()) memberProfiles.remove(uid) else memberProfiles[uid] = profileOf(s)
                _members.value = memberProfiles.values.sortedByDescending { it.updatedAt }
            }
        }
        _members.value = memberProfiles.values.filter { it.uid in wanted }.sortedByDescending { it.updatedAt }
    }

    private fun listenGroup(gid: String) {
        listenedGroup = gid
        val g = db.collection("groups").document(gid)
        groupListeners = listOf(
            g.addSnapshotListener { s, e ->
                if (e != null) { report("grupo", e); return@addSnapshotListener }
                if (s == null || !s.exists()) { _group.value = null; return@addSnapshotListener }
                val group = Group(gid, s.getString("name").orEmpty(), s.getString("owner").orEmpty(),
                    (s.get("members") as? List<*>)?.filterIsInstance<String>().orEmpty())
                _group.value = group
                syncMembers(group.members)
            },
            g.collection("events").orderBy("createdAt", Query.Direction.DESCENDING).limit(80).addSnapshotListener { s, e ->
                if (e != null) { report("avisos", e); return@addSnapshotListener }
                _events.value = s?.documents?.map(::eventOf).orEmpty()
            },
            g.collection("shares").orderBy("createdAt", Query.Direction.DESCENDING).limit(60).addSnapshotListener { s, e ->
                if (e != null) { report("recomendações", e); return@addSnapshotListener }
                _shares.value = s?.documents?.map { d ->
                    Share(d.id, d.getString("uid").orEmpty(), d.getString("name").orEmpty(), d.getString("photo").orEmpty(),
                        d.getString("mangaUrl").orEmpty(), d.getString("title").orEmpty(), d.getString("cover").orEmpty(),
                        d.getString("note").orEmpty(), d.getLong("createdAt") ?: 0,
                        (d.get("to") as? List<*>)?.filterIsInstance<String>().orEmpty())
                }.orEmpty()
            },
            g.collection("ratings").addSnapshotListener { s, e ->
                if (e != null) { report("notas", e); return@addSnapshotListener }
                _ratings.value = s?.documents?.map { d ->
                    Rating(d.getString("uid").orEmpty(), d.getString("mangaId").orEmpty(),
                        d.getString("chapterId").orEmpty(), (d.getLong("stars") ?: 0).toInt())
                }.orEmpty()
            },
        )
    }

    fun eventOf(d: DocumentSnapshot) = Event(d.id, d.getString("uid").orEmpty(), d.getString("name").orEmpty(),
        d.getString("photo").orEmpty(), d.getString("type").orEmpty(), d.getString("mangaId").orEmpty(),
        d.getString("mangaUrl").orEmpty(), d.getString("title").orEmpty(), d.getString("cover").orEmpty(),
        d.getString("chapter").orEmpty(), (d.getLong("count") ?: 0).toInt(), (d.getLong("stars") ?: 0).toInt(),
        d.getString("text").orEmpty(), d.getLong("createdAt") ?: 0, d.getString("chapterId").orEmpty(),
        (d.get("to") as? List<*>)?.filterIsInstance<String>().orEmpty())

    private fun profileOf(d: DocumentSnapshot): Profile {
        val reading = (d.get("reading") as? Map<*, *>).orEmpty().values.mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            ReadingItem(m["mangaId"] as? String ?: "", m["title"] as? String ?: "", m["url"] as? String ?: "",
                m["cover"] as? String ?: "", m["chapter"] as? String ?: "", (m["chapterIndex"] as? Number)?.toInt() ?: 0,
                (m["total"] as? Number)?.toInt() ?: 0, (m["updatedAt"] as? Number)?.toLong() ?: 0)
        }.sortedByDescending { it.updatedAt }
        val library = (d.get("library") as? List<*>).orEmpty().mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            LibItem(m["mangaId"] as? String ?: "", m["title"] as? String ?: "", m["url"] as? String ?: "",
                m["cover"] as? String ?: "", (m["read"] as? Number)?.toInt() ?: 0, (m["total"] as? Number)?.toInt() ?: 0)
        }
        return Profile(d.id, d.getString("name").orEmpty(), d.getString("photo").orEmpty(), d.getString("groupId").orEmpty(),
            (d.getLong("stars") ?: 0).toInt(), d.getBoolean("shareReading") ?: true, reading, d.getLong("updatedAt") ?: 0,
            (d.getLong("week") ?: 0).toInt(), library)
    }

    // ---------------------------------------------------------------- login

    /** Abre a escolha de conta Google e entra no Firebase com ela. */
    suspend fun signIn(activity: Activity) {
        check(available) { "A comunidade não está configurada neste APK." }
        val clientIdRes = activity.resources.getIdentifier("default_web_client_id", "string", activity.packageName)
        check(clientIdRes != 0) { "Falta o login Google no projeto Firebase (ID do cliente web)." }
        val option = GetSignInWithGoogleOption.Builder(activity.getString(clientIdRes)).build()
        val result = CredentialManager.create(activity).getCredential(activity,
            GetCredentialRequest.Builder().addCredentialOption(option).build())
        val credential = result.credential
        check(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            "Credencial inesperada."
        }
        val google = GoogleIdTokenCredential.createFrom(credential.data)
        auth.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).await()
        publishAll()
    }

    suspend fun signOut(context: Context) {
        auth.signOut()
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    // ---------------------------------------------------------------- grupo

    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** Cria o grupo e devolve o código de convite (6 letras e números). */
    suspend fun createGroup(name: String): String {
        val uid = auth.currentUser?.uid ?: error("Entre com o Google primeiro.")
        repeat(5) {
            val code = (1..6).map { CODE_CHARS.random() }.joinToString("")
            val ref = db.collection("groups").document(code)
            if (!ref.get().await().exists()) {
                ref.set(mapOf("name" to name.trim().ifBlank { "Meu grupo" }, "owner" to uid,
                    "members" to listOf(uid), "createdAt" to System.currentTimeMillis())).await()
                db.collection("users").document(uid).set(mapOf("groupId" to code), SetOptions.merge()).await()
                return code
            }
        }
        error("Não consegui gerar um código livre. Tente de novo.")
    }

    suspend fun joinGroup(rawCode: String) {
        val uid = auth.currentUser?.uid ?: error("Entre com o Google primeiro.")
        val code = rawCode.trim().uppercase()
        val ref = db.collection("groups").document(code)
        if (code.length != 6 || !ref.get().await().exists()) error("Código não encontrado. Confira com quem te convidou.")
        ref.update("members", FieldValue.arrayUnion(uid)).await()
        db.collection("users").document(uid).set(mapOf("groupId" to code), SetOptions.merge()).await()
    }

    suspend fun leaveGroup() {
        val uid = auth.currentUser?.uid ?: return
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        runCatching { db.collection("groups").document(gid).update("members", FieldValue.arrayRemove(uid)).await() }
        db.collection("users").document(uid).set(mapOf("groupId" to ""), SetOptions.merge()).await()
    }

    fun setShareReading(on: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        db.collection("users").document(uid).set(mapOf("shareReading" to on,
            "reading" to if (on) readingMap() else emptyMap<String, Any>(),
            "library" to if (on) libraryList() else emptyList<Any>()), SetOptions.merge())
    }

    /** Estrelas dos últimos 7 dias (capítulos lidos na semana), para o ranking semanal. */
    fun weekStars(): Int {
        val since = System.currentTimeMillis() - 7 * 86400_000L
        return Library.mangas.value.sumOf { m -> m.chapters.count { it.read && it.readAt >= since } }
    }

    /** A biblioteca que aparece no perfil: até 150 obras, as mais recentes primeiro. */
    private fun libraryList(): List<Map<String, Any>> =
        Library.mangas.value.sortedByDescending { maxOf(it.lastReadAt, it.lastChecked) }.take(150).map { m ->
            mapOf("mangaId" to m.id, "title" to m.title, "url" to m.url, "cover" to m.coverUrl,
                "read" to m.chapters.count { it.read }, "total" to m.chapters.size)
        }

    // ---------------------------------------------------------------- progresso e estrelas

    /** 1 estrela por capítulo lido, somando toda a biblioteca. */
    fun starsEarned(): Int = Library.mangas.value.sumOf { m -> m.chapters.count { it.read } }

    private fun readingMap(): Map<String, Any> =
        Library.mangas.value.filter { m -> m.lastReadAt > 0 }.sortedByDescending { it.lastReadAt }.take(8).associate { m ->
            val c = m.chapters.filter { it.readAt > 0 }.maxByOrNull { it.readAt }
            m.id to mapOf("mangaId" to m.id, "title" to m.title, "url" to m.url, "cover" to m.coverUrl,
                "chapter" to (c?.title ?: ""), "chapterIndex" to (m.chapters.indexOf(c) + 1),
                "total" to m.chapters.size, "updatedAt" to m.lastReadAt)
        }

    private var lastPublish = 0L
    private var pendingPublish: kotlinx.coroutines.Job? = null

    /** Atualiza o que estou lendo e as estrelas. Chamado ao abrir e ao terminar capítulos. */
    fun publishProgress(force: Boolean = false) {
        if (!available) return
        val uid = auth.currentUser?.uid ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPublish < 20_000) { // poupa a cota grátis, mas não perde a última leitura
            if (pendingPublish?.isActive != true) pendingPublish = scope.launch {
                kotlinx.coroutines.delay(20_000 - (now - lastPublish)); publishProgress(force = true)
            }
            return
        }
        pendingPublish?.cancel(); pendingPublish = null
        lastPublish = now
        val share = _me.value?.shareReading ?: true
        val data = mutableMapOf<String, Any>("stars" to starsEarned(), "updatedAt" to now)
        if (share) data["reading"] = readingMap()
        val ref = db.collection("users").document(uid)
        ref.set(data, SetOptions.merge())
        // Separado: se as regras do Firestore ainda forem as antigas, só esta parte é recusada.
        ref.set(mutableMapOf<String, Any>("week" to weekStars()).apply { if (share) put("library", libraryList()) }, SetOptions.merge())
            .addOnFailureListener { Log.w(TAG, "biblioteca no perfil", it) }
    }

    private fun publishAll() = publishProgress(force = true)

    // ---------------------------------------------------------------- recomendações

    /**
     * Compartilha a obra. Cada pessoa tem um só compartilhamento por obra: compartilhar de novo
     * junta os destinatários no mesmo cartão (sem duplicar) e só avisa quem ainda não tinha recebido.
     * Devolve quantas pessoas novas receberam (-1 = o grupo todo).
     */
    suspend fun recommend(manga: Manga, note: String, to: List<String> = emptyList()): Int {
        val u = auth.currentUser ?: error("Entre com o Google primeiro.")
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: error("Entre em um grupo primeiro.")
        val ref = db.collection("groups").document(gid).collection("shares").document("${u.uid}_${manga.id}")
        val old = ref.get().await().takeIf { it.exists() }
        val oldTo = (old?.get("to") as? List<*>)?.filterIsInstance<String>()
        // Lista vazia = grupo todo.
        val merged = when { oldTo == null -> to; oldTo.isEmpty() || to.isEmpty() -> emptyList(); else -> (oldTo + to).distinct() }
        val fresh = when { oldTo == null -> to; oldTo.isEmpty() -> emptyList(); to.isEmpty() -> null; else -> to - oldTo.toSet() }
        if (old != null && fresh != null && fresh.isEmpty()) return 0 // já tinha mandado para essas pessoas
        val now = System.currentTimeMillis()
        val trimmed = note.trim().take(300).ifBlank { old?.getString("note").orEmpty() }
        ref.set(mapOf(
            "uid" to u.uid, "name" to (u.displayName ?: ""), "photo" to (u.photoUrl?.toString() ?: ""),
            "mangaUrl" to manga.url, "title" to manga.title, "cover" to manga.coverUrl,
            "note" to trimmed, "createdAt" to now, "to" to merged,
        )).await()
        // O aviso vai só para quem é novo (fresh == null: passou a ser para o grupo todo).
        postEvent("share_${manga.id}", "share", manga, text = trimmed, to = fresh ?: emptyList())
        return if (merged.isEmpty()) -1 else fresh?.size ?: -1
    }

    fun deleteShare(id: String) {
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        db.collection("groups").document(gid).collection("shares").document(id).delete()
    }

    // ---------------------------------------------------------------- notas

    /** Nota de 1 a 5 para a obra (chapterId vazio) ou para um capítulo. 0 apaga a nota. */
    fun rate(mangaId: String, chapterId: String, stars: Int) {
        val uid = auth.currentUser?.uid ?: return
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        val ref = db.collection("groups").document(gid).collection("ratings")
            .document("${uid}_${mangaId}_${chapterId.ifBlank { "obra" }}")
        if (stars <= 0) ref.delete()
        else {
            ref.set(mapOf("uid" to uid, "mangaId" to mangaId, "chapterId" to chapterId, "stars" to stars.coerceIn(1, 5),
                "updatedAt" to System.currentTimeMillis()))
        }
    }

    fun myRating(ratings: List<Rating>, mangaId: String, chapterId: String = ""): Int =
        ratings.firstOrNull { it.uid == auth.currentUser?.uid && it.mangaId == mangaId && it.chapterId == chapterId }?.stars ?: 0

    fun average(ratings: List<Rating>, mangaId: String, chapterId: String = ""): Pair<Double, Int> {
        val list = ratings.filter { it.mangaId == mangaId && it.chapterId == chapterId }
        return (if (list.isEmpty()) 0.0 else list.map { it.stars }.average()) to list.size
    }

    // ---------------------------------------------------------------- comentários

    fun comments(mangaId: String, chapterId: String): Flow<List<Comment>> {
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return flowOf(emptyList())
        return callbackFlow {
            val reg = db.collection("groups").document(gid).collection("comments")
                .whereEqualTo("mangaId", mangaId).whereEqualTo("chapterId", chapterId)
                .addSnapshotListener { s, e ->
                    if (e != null) { Log.w(TAG, "comentários", e); return@addSnapshotListener }
                    trySend(s?.documents?.map { d ->
                        Comment(d.id, d.getString("uid").orEmpty(), d.getString("name").orEmpty(), d.getString("photo").orEmpty(),
                            d.getString("mangaId").orEmpty(), d.getString("chapterId").orEmpty(),
                            d.getString("chapterTitle").orEmpty(), d.getString("text").orEmpty(), d.getLong("createdAt") ?: 0)
                    }.orEmpty().sortedBy { it.createdAt })
                }
            awaitClose { reg.remove() }
        }
    }

    suspend fun comment(manga: Manga, chapter: Chapter, text: String) {
        val u = auth.currentUser ?: error("Entre com o Google primeiro.")
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: error("Entre em um grupo primeiro.")
        val doc = db.collection("groups").document(gid).collection("comments").add(mapOf(
            "uid" to u.uid, "name" to (u.displayName ?: ""), "photo" to (u.photoUrl?.toString() ?: ""),
            "mangaId" to manga.id, "chapterId" to chapter.id, "chapterTitle" to chapter.title,
            "text" to text.trim().take(1000), "createdAt" to System.currentTimeMillis(),
        )).await()
        postEvent("comment_${doc.id}", "comment", manga, chapter = chapter.title, text = text.trim().take(200), chapterId = chapter.id)
    }

    // ---------------------------------------------------------------- avisos do grupo

    /**
     * Grava um aviso. O id fixo por pessoa + assunto faz o aviso novo substituir o antigo
     * (ex.: "leu 3 capítulos de Naruto" vira "leu 5"), então o mural não enche de repetição.
     */
    private fun postEvent(key: String, type: String, manga: Manga, chapter: String = "", count: Int = 0,
                          stars: Int = 0, text: String = "", chapterId: String = "", to: List<String> = emptyList()) {
        val u = auth.currentUser ?: return
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        db.collection("groups").document(gid).collection("events").document("${u.uid}_$key").set(mapOf(
            "uid" to u.uid, "name" to (u.displayName ?: ""), "photo" to (u.photoUrl?.toString() ?: ""), "type" to type,
            "mangaId" to manga.id, "mangaUrl" to manga.url, "title" to manga.title, "cover" to manga.coverUrl,
            "chapter" to chapter, "count" to count, "stars" to stars, "text" to text, "createdAt" to System.currentTimeMillis(),
            "chapterId" to chapterId, "to" to to,
        )).addOnFailureListener { Log.w(TAG, "aviso", it) }
    }

    private val STAR_MILESTONES = listOf(10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000)

    /**
     * Observa a biblioteca e transforma mudanças em avisos: obra nova, capítulos lidos
     * (somados numa janela de 6 h), obra terminada e marcos de estrelas.
     * "Marcar tudo como lido" (muitos capítulos de uma vez) não vira aviso.
     */
    private fun watchLibrary() {
        scope.launch {
            var previous: Map<String, Manga>? = null
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            Library.mangas.debounce(3_000).collect { list ->
                val now = list.associateBy { it.id }
                val before = previous
                previous = now
                CloudSync.onLocalChange(list, before?.values?.toList())
                if (before == null || auth.currentUser == null || _me.value?.groupId.isNullOrBlank()) return@collect
                publishProgress()
                if (_me.value?.shareReading == false) return@collect
                var readDelta = 0
                // Leitura de capítulo não vira aviso (fica no perfil); só as conquistas.
                for (m in list) {
                    val old = before[m.id] ?: continue
                    val n = m.chapters.count { it.read } - old.chapters.count { it.read }
                    if (n <= 0 || n > 30) continue
                    readDelta += n
                    if (m.chapters.isNotEmpty() && m.chapters.all { it.read } && !old.chapters.all { it.read })
                        postEvent("done_${m.id}", "done", m, count = m.chapters.size)
                }
                if (readDelta > 0) {
                    val stars = starsEarned()
                    STAR_MILESTONES.lastOrNull { it in (stars - readDelta + 1)..stars }?.let { milestone ->
                        val m = list.maxByOrNull { it.lastReadAt } ?: return@let
                        postEvent("stars_$milestone", "stars", m, count = milestone)
                    }
                }
            }
        }
    }

    fun deleteComment(id: String) {
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        db.collection("groups").document(gid).collection("comments").document(id).delete()
    }

    val myUid: String? get() = if (available) auth.currentUser?.uid else null

    /** Frase do aviso, ex.: "Jenny leu 3 capítulos de Naruto (até Cap. 12)". */
    fun describe(e: Event): String {
        val who = e.name.substringBefore(" ").ifBlank { "Alguém" }
        return when (e.type) {
            "read" -> if (e.count > 1) "$who leu ${e.count} capítulos de ${e.title} (até ${e.chapter})"
                else "$who leu ${e.chapter} de ${e.title}"
            "add" -> "$who adicionou ${e.title} à biblioteca"
            "rate" -> "$who deu ${"★".repeat(e.stars)} para ${if (e.chapter.isBlank()) e.title else "${e.chapter} de ${e.title}"}"
            "share" -> if (e.to.isEmpty()) "$who compartilhou ${e.title} com o grupo" else "$who compartilhou ${e.title} com você"
            "comment" -> "$who comentou em ${e.chapter} de ${e.title}"
            "stars" -> "$who chegou a ${e.count} estrelas ⭐"
            "done" -> "$who terminou ${e.title} (${e.count} capítulos) 🏁"
            else -> "$who mexeu em ${e.title}"
        }
    }

    /** Para o aviso em segundo plano: avisos de outras pessoas desde a última notificação. */
    suspend fun pendingNotifications(context: Context): List<Event> {
        if (!available) return emptyList()
        appContext = appContext ?: context.applicationContext
        val level = notifyLevel
        val uid = auth.currentUser?.uid ?: return emptyList()
        if (level == 0) return emptyList()
        val gid = db.collection("users").document(uid).get().await().getString("groupId").orEmpty()
        if (gid.isBlank()) return emptyList()
        val since = maxOf(prefs.getLong("notifiedAt", 0), prefs.getLong("seenAt", 0), System.currentTimeMillis() - 3 * 86400_000L)
        val list = db.collection("groups").document(gid).collection("events").whereGreaterThan("createdAt", since)
            .get().await().documents.map(::eventOf)
            .filter { it.uid != uid && it.visibleTo(uid) && (level == 2 || it.important) }.sortedByDescending { it.createdAt }
        prefs.edit().putLong("notifiedAt", System.currentTimeMillis()).apply()
        return list
    }
}
