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

    data class Profile(
        val uid: String, val name: String, val photo: String, val groupId: String,
        val stars: Int, val shareReading: Boolean, val reading: List<ReadingItem>, val updatedAt: Long,
    )

    data class Group(val id: String, val name: String, val owner: String, val members: List<String>)

    data class Share(
        val id: String, val uid: String, val name: String, val photo: String,
        val mangaUrl: String, val title: String, val cover: String, val note: String, val createdAt: Long,
    )

    data class Rating(val uid: String, val mangaId: String, val chapterId: String, val stars: Int)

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
        auth.addAuthStateListener { a -> onUser(a.currentUser) }
    }

    private fun onUser(u: FirebaseUser?) {
        _user.value = u
        meListener?.remove(); meListener = null
        stopGroup()
        _me.value = null
        if (u == null) return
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
    }

    private fun stopGroup() {
        groupListeners.forEach { it.remove() }
        groupListeners = emptyList(); listenedGroup = null
        _group.value = null; _members.value = emptyList(); _shares.value = emptyList(); _ratings.value = emptyList()
    }

    private fun listenGroup(gid: String) {
        listenedGroup = gid
        val g = db.collection("groups").document(gid)
        groupListeners = listOf(
            g.addSnapshotListener { s, e ->
                if (e != null || s == null || !s.exists()) { _group.value = null; return@addSnapshotListener }
                _group.value = Group(gid, s.getString("name").orEmpty(), s.getString("owner").orEmpty(),
                    (s.get("members") as? List<*>)?.filterIsInstance<String>().orEmpty())
            },
            db.collection("users").whereEqualTo("groupId", gid).addSnapshotListener { s, e ->
                if (e != null) { Log.w(TAG, "membros", e); return@addSnapshotListener }
                _members.value = s?.documents?.map(::profileOf).orEmpty().sortedByDescending { it.updatedAt }
            },
            g.collection("shares").orderBy("createdAt", Query.Direction.DESCENDING).limit(60).addSnapshotListener { s, e ->
                if (e != null) { Log.w(TAG, "recomendações", e); return@addSnapshotListener }
                _shares.value = s?.documents?.map { d ->
                    Share(d.id, d.getString("uid").orEmpty(), d.getString("name").orEmpty(), d.getString("photo").orEmpty(),
                        d.getString("mangaUrl").orEmpty(), d.getString("title").orEmpty(), d.getString("cover").orEmpty(),
                        d.getString("note").orEmpty(), d.getLong("createdAt") ?: 0)
                }.orEmpty()
            },
            g.collection("ratings").addSnapshotListener { s, e ->
                if (e != null) { Log.w(TAG, "notas", e); return@addSnapshotListener }
                _ratings.value = s?.documents?.map { d ->
                    Rating(d.getString("uid").orEmpty(), d.getString("mangaId").orEmpty(),
                        d.getString("chapterId").orEmpty(), (d.getLong("stars") ?: 0).toInt())
                }.orEmpty()
            },
        )
    }

    private fun profileOf(d: DocumentSnapshot): Profile {
        val reading = (d.get("reading") as? Map<*, *>).orEmpty().values.mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            ReadingItem(m["mangaId"] as? String ?: "", m["title"] as? String ?: "", m["url"] as? String ?: "",
                m["cover"] as? String ?: "", m["chapter"] as? String ?: "", (m["chapterIndex"] as? Number)?.toInt() ?: 0,
                (m["total"] as? Number)?.toInt() ?: 0, (m["updatedAt"] as? Number)?.toLong() ?: 0)
        }.sortedByDescending { it.updatedAt }
        return Profile(d.id, d.getString("name").orEmpty(), d.getString("photo").orEmpty(), d.getString("groupId").orEmpty(),
            (d.getLong("stars") ?: 0).toInt(), d.getBoolean("shareReading") ?: true, reading, d.getLong("updatedAt") ?: 0)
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
            "reading" to if (on) readingMap() else emptyMap<String, Any>()), SetOptions.merge())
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

    /** Atualiza o que estou lendo e as estrelas. Chamado ao abrir e ao terminar capítulos. */
    fun publishProgress(force: Boolean = false) {
        if (!available) return
        val uid = auth.currentUser?.uid ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPublish < 20_000) return // poupa a cota grátis
        lastPublish = now
        val share = _me.value?.shareReading ?: true
        val data = mutableMapOf<String, Any>("stars" to starsEarned(), "updatedAt" to now)
        if (share) data["reading"] = readingMap()
        db.collection("users").document(uid).set(data, SetOptions.merge())
    }

    private fun publishAll() = publishProgress(force = true)

    // ---------------------------------------------------------------- recomendações

    suspend fun recommend(manga: Manga, note: String) {
        val u = auth.currentUser ?: error("Entre com o Google primeiro.")
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: error("Entre em um grupo primeiro.")
        db.collection("groups").document(gid).collection("shares").add(mapOf(
            "uid" to u.uid, "name" to (u.displayName ?: ""), "photo" to (u.photoUrl?.toString() ?: ""),
            "mangaUrl" to manga.url, "title" to manga.title, "cover" to manga.coverUrl,
            "note" to note.trim().take(300), "createdAt" to System.currentTimeMillis(),
        )).await()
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
        else ref.set(mapOf("uid" to uid, "mangaId" to mangaId, "chapterId" to chapterId, "stars" to stars.coerceIn(1, 5),
            "updatedAt" to System.currentTimeMillis()))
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
        db.collection("groups").document(gid).collection("comments").add(mapOf(
            "uid" to u.uid, "name" to (u.displayName ?: ""), "photo" to (u.photoUrl?.toString() ?: ""),
            "mangaId" to manga.id, "chapterId" to chapter.id, "chapterTitle" to chapter.title,
            "text" to text.trim().take(1000), "createdAt" to System.currentTimeMillis(),
        )).await()
    }

    fun deleteComment(id: String) {
        val gid = _me.value?.groupId?.takeIf { it.isNotBlank() } ?: return
        db.collection("groups").document(gid).collection("comments").document(id).delete()
    }

    val myUid: String? get() = if (available) auth.currentUser?.uid else null
}
