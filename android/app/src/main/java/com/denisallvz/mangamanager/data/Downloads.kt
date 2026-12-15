package com.denisallvz.mangamanager.data

import android.content.Context
import com.denisallvz.mangamanager.work.Jobs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

enum class TaskState { QUEUED, RUNNING, FAILED }

data class DownloadTask(
    val mangaId: String, val chapterId: String,
    val mangaTitle: String, val chapterTitle: String,
    val state: TaskState = TaskState.QUEUED, val done: Int = 0, val total: Int = 0, val error: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("mangaId", mangaId).put("chapterId", chapterId)
        .put("mangaTitle", mangaTitle).put("chapterTitle", chapterTitle)
        .put("failed", state == TaskState.FAILED).put("error", error)
}

/** Fila de downloads, salva em disco para continuar depois de fechar o app. */
object Downloads {
    private lateinit var file: File
    private val lock = Any()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    @Volatile private var cancelled = setOf<String>()

    fun init(context: Context) {
        file = File(context.filesDir, "downloads.json")
        _tasks.value = runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { arr.getJSONObject(it) }.map {
                DownloadTask(it.getString("mangaId"), it.getString("chapterId"), it.optString("mangaTitle"),
                    it.optString("chapterTitle"), if (it.optBoolean("failed")) TaskState.FAILED else TaskState.QUEUED,
                    error = it.optString("error"))
            }
        }.getOrDefault(emptyList())
    }

    private fun set(list: List<DownloadTask>, save: Boolean = true) = synchronized(lock) {
        _tasks.value = list
        if (save) runCatching { file.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()) }
    }

    private fun change(chapterId: String, save: Boolean = false, f: (DownloadTask) -> DownloadTask) = synchronized(lock) {
        set(_tasks.value.map { if (it.chapterId == chapterId) f(it) else it }, save)
    }

    fun enqueue(context: Context, mangaId: String, chapterIds: Collection<String>) {
        val manga = Library.manga(mangaId) ?: return
        synchronized(lock) {
            val queued = _tasks.value.map { it.chapterId }.toSet()
            val fresh = manga.chapters.filter { it.id in chapterIds && !it.downloaded && it.id !in queued }
                .map { DownloadTask(manga.id, it.id, manga.title, it.title) }
            // Tarefas com falha voltam para a fila ao pedir de novo.
            val retried = _tasks.value.map {
                if (it.chapterId in chapterIds && it.state == TaskState.FAILED) it.copy(state = TaskState.QUEUED, error = "") else it
            }
            cancelled = cancelled - chapterIds.toSet()
            set(retried + fresh)
        }
        Jobs.startDownloads(context)
    }

    fun retryFailed(context: Context) {
        set(_tasks.value.map { it.copy(state = TaskState.QUEUED, error = "") })
        Jobs.startDownloads(context)
    }

    fun cancel(chapterId: String) = synchronized(lock) {
        cancelled = cancelled + chapterId
        set(_tasks.value.filterNot { it.chapterId == chapterId })
    }

    fun cancelAll() = synchronized(lock) {
        cancelled = cancelled + _tasks.value.map { it.chapterId }
        set(emptyList())
    }

    fun resumeIfPending(context: Context) {
        if (_tasks.value.any { it.state != TaskState.FAILED }) Jobs.startDownloads(context)
    }

    /** Executado pelo DownloadWorker: processa a fila até esvaziar. */
    suspend fun runQueue(onProgress: (DownloadTask, Int) -> Unit) {
        while (true) {
            val task = synchronized(lock) {
                _tasks.value.firstOrNull { it.state == TaskState.QUEUED }
            } ?: return
            val blocked = Library.manga(task.mangaId)?.takeIf { it.downloadBlocked }
            if (blocked != null) {
                // Obra de site que bloqueia downloads: falha na hora, sem insistir com o site.
                change(task.chapterId, save = true) { it.copy(state = TaskState.FAILED, error = blocked.blockedReason) }
                continue
            }
            change(task.chapterId) { it.copy(state = TaskState.RUNNING) }
            try {
                downloadChapter(task) { done, total ->
                    change(task.chapterId) { it.copy(done = done, total = total) }
                    onProgress(task, _tasks.value.count { it.state != TaskState.FAILED })
                }
                synchronized(lock) { set(_tasks.value.filterNot { it.chapterId == task.chapterId }) }
            } catch (e: CancelledDownload) {
                Library.chapterDir(task.mangaId, task.chapterId).deleteRecursively()
            } catch (e: BlockedSourceException) {
                Library.chapterDir(task.mangaId, task.chapterId).deleteRecursively()
                Library.update(task.mangaId) { it.copy(blockedReason = e.message.orEmpty()) }
                change(task.chapterId, save = true) { it.copy(state = TaskState.FAILED, error = e.message ?: "Download bloqueado pelo site") }
            } catch (e: Exception) {
                change(task.chapterId, save = true) { it.copy(state = TaskState.FAILED, error = e.message ?: "Erro desconhecido") }
            }
        }
    }

    private class CancelledDownload : Exception()

    private suspend fun downloadChapter(task: DownloadTask, progress: (Int, Int) -> Unit) {
        val manga = Library.manga(task.mangaId) ?: throw CancelledDownload()
        val chapter = manga.chapters.firstOrNull { it.id == task.chapterId } ?: throw CancelledDownload()
        val (urls, referer) = Sources.chapterPages(chapter.url)
        if (urls.isEmpty()) throw SourceException("O capítulo não tem páginas disponíveis.")
        val dir = Library.chapterDir(manga.id, chapter.id).apply { mkdirs() }
        val done = AtomicInteger(0)
        val gate = Semaphore(2)
        progress(0, urls.size)
        coroutineScope {
            urls.mapIndexed { index, url ->
                async {
                    gate.withPermit {
                        if (task.chapterId in cancelled) throw CancelledDownload()
                        val ext = Regex("\\.(jpe?g|png|webp|gif|avif)(?:$|\\?)", RegexOption.IGNORE_CASE)
                            .find(url)?.groupValues?.get(1)?.lowercase() ?: "jpg"
                        val target = File(dir, "%04d.%s".format(index + 1, ext))
                        if (!target.exists() || target.length() == 0L) {
                            Net.downloadImage(url, referer.ifBlank { chapter.url }, target)
                            delay(150) // ritmo educado com o site
                        }
                        progress(done.incrementAndGet(), urls.size)
                    }
                }
            }.awaitAll()
        }
        Library.updateChapter(manga.id, chapter.id) { it.copy(downloaded = true, pageCount = urls.size) }
    }
}
