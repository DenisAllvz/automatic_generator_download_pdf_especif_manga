package com.denisallvz.mangamanager.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Biblioteca local: tudo fica dentro do armazenamento privado do app
 * (files/library.json + files/library/<obra>/<capítulo>/0001.jpg ...).
 */
object Library {
    private lateinit var root: File
    private val lock = Any()

    private val _mangas = MutableStateFlow<List<Manga>>(emptyList())
    val mangas: StateFlow<List<Manga>> = _mangas.asStateFlow()

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun init(context: Context) {
        root = context.filesDir
        synchronized(lock) {
            _mangas.value = readJson("library.json")?.optJSONArray("mangas")?.let { arr ->
                (0 until arr.length()).mapNotNull { runCatching { Manga.fromJson(arr.getJSONObject(it)) }.getOrNull() }
            } ?: emptyList()
            _settings.value = readJson("settings.json")?.let { Settings.fromJson(it) } ?: Settings()
        }
    }

    private fun readJson(name: String): JSONObject? {
        val file = File(root, name)
        val backup = File(root, "$name.bak")
        for (f in listOf(file, backup)) {
            if (f.exists()) runCatching { return JSONObject(f.readText()) }
        }
        return null
    }

    /** Escrita atômica com cópia de segurança: um travamento nunca apaga a biblioteca. */
    private fun writeJson(name: String, data: JSONObject) {
        val file = File(root, name)
        val tmp = File(root, "$name.tmp")
        tmp.writeText(data.toString())
        if (file.exists()) file.copyTo(File(root, "$name.bak"), overwrite = true)
        if (!tmp.renameTo(file)) {
            file.delete(); tmp.renameTo(file)
        }
    }

    private fun persist() {
        writeJson("library.json", JSONObject().put("version", 1)
            .put("mangas", JSONArray().apply { _mangas.value.forEach { put(it.toJson()) } }))
    }

    fun manga(id: String): Manga? = _mangas.value.firstOrNull { it.id == id }

    fun mangaByUrl(url: String): Manga? = _mangas.value.firstOrNull { it.url == url || it.id == idFor(url) }

    fun upsert(manga: Manga) = synchronized(lock) {
        val list = _mangas.value.toMutableList()
        val index = list.indexOfFirst { it.id == manga.id }
        if (index >= 0) list[index] = manga else list.add(0, manga)
        _mangas.value = list
        persist()
    }

    fun update(id: String, change: (Manga) -> Manga) = synchronized(lock) {
        _mangas.value = _mangas.value.map { if (it.id == id) change(it) else it }
        persist()
    }

    fun updateChapter(mangaId: String, chapterId: String, change: (Chapter) -> Chapter) =
        update(mangaId) { m -> m.copy(chapters = m.chapters.map { if (it.id == chapterId) change(it) else it }) }

    fun remove(id: String) = synchronized(lock) {
        _mangas.value = _mangas.value.filterNot { it.id == id }
        persist()
        mangaDir(id).deleteRecursively()
        coverFile(id).delete()
    }

    fun updateSettings(change: (Settings) -> Settings) = synchronized(lock) {
        _settings.value = change(_settings.value)
        writeJson("settings.json", _settings.value.toJson())
    }

    /**
     * Junta a lista nova do site com o que já existe: mantém leitura/download,
     * marca como "novo" o que apareceu agora. Capítulos que sumiram do site mas
     * estão baixados continuam na biblioteca.
     */
    fun mergeChapters(old: List<Chapter>, fresh: List<Chapter>, markNew: Boolean): Pair<List<Chapter>, List<Chapter>> {
        val known = old.associateBy { it.id }
        val now = System.currentTimeMillis()
        val added = mutableListOf<Chapter>()
        val merged = fresh.map { c ->
            known[c.id]?.copy(title = c.title) ?: c.copy(isNew = markNew, foundAt = if (markNew) now else 0)
                .also { if (markNew) added.add(it) }
        }
        val freshIds = fresh.map { it.id }.toSet()
        val kept = old.filter { it.id !in freshIds && it.downloaded }
        return (merged + kept) to added
    }

    // ---- arquivos -------------------------------------------------------
    fun mangaDir(mangaId: String) = File(root, "library/$mangaId")
    fun chapterDir(mangaId: String, chapterId: String) = File(mangaDir(mangaId), chapterId)
    fun coverFile(mangaId: String) = File(root, "covers/$mangaId.img")

    fun pageFiles(mangaId: String, chapterId: String): List<File> =
        chapterDir(mangaId, chapterId).listFiles { f -> f.isFile && !f.name.endsWith(".part") }
            ?.sortedBy { it.name } ?: emptyList()

    fun deleteChapterFiles(mangaId: String, chapterId: String) {
        chapterDir(mangaId, chapterId).deleteRecursively()
        updateChapter(mangaId, chapterId) { it.copy(downloaded = false, pageCount = 0) }
    }

    fun storageBytes(): Long = File(root, "library").walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    // ---- backup ---------------------------------------------------------
    fun exportBackup(): String = JSONObject().put("app", "MangaManager-Android").put("version", 1)
        .put("exportedAt", System.currentTimeMillis())
        .put("mangas", JSONArray().apply {
            _mangas.value.forEach { m ->
                // Só metadados e progresso: as imagens são baixadas de novo depois.
                val o = m.toJson()
                val chapters = o.getJSONArray("chapters")
                for (i in 0 until chapters.length()) chapters.getJSONObject(i).put("downloaded", false).put("pageCount", 0)
                put(o)
            }
        }).toString(2)

    fun importBackup(text: String): Int = synchronized(lock) {
        val arr = JSONObject(text).getJSONArray("mangas")
        var added = 0
        val list = _mangas.value.toMutableList()
        for (i in 0 until arr.length()) {
            val m = Manga.fromJson(arr.getJSONObject(i))
            if (list.none { it.id == m.id }) { list.add(m); added++ }
        }
        _mangas.value = list
        persist()
        added
    }
}
