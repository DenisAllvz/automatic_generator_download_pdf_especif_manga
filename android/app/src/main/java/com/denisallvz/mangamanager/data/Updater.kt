package com.denisallvz.mangamanager.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CheckProgress(val running: Boolean = false, val current: String = "", val done: Int = 0, val total: Int = 0)

/** Checagem de capítulos novos (semanal automática ou pelo botão). */
object Updater {
    private val _progress = MutableStateFlow(CheckProgress())
    val progress: StateFlow<CheckProgress> = _progress.asStateFlow()

    /** Adiciona uma obra nova a partir do link (obra ou capítulo). */
    suspend fun add(context: Context, url: String): Manga {
        var remote = Sources.mangaInfo(url.trim())
        if (remote.cover.isBlank() && remote.chapters.isNotEmpty()) {
            // Sem capa no site (ex.: MangaLivre): usa a 1ª página do 1º capítulo, como o app de PC faz com o PDF.
            val first = runCatching { Sources.chapterPages(remote.chapters.first().url).first.firstOrNull() }.getOrNull()
            if (first != null) remote = remote.copy(cover = first)
        }
        val existing = Library.mangaByUrl(remote.url)
        val manga = if (existing != null) {
            val (chapters, _) = Library.mergeChapters(existing.chapters, remote.chapters, markNew = false)
            existing.copy(title = remote.title, description = remote.description.ifBlank { existing.description },
                coverUrl = remote.cover.ifBlank { existing.coverUrl }, chapters = chapters,
                lastChecked = System.currentTimeMillis(), lastError = "")
        } else Manga(url = remote.url, title = remote.title, description = remote.description,
            coverUrl = remote.cover, source = remote.source, chapters = remote.chapters,
            lastChecked = System.currentTimeMillis())
        Library.upsert(manga)
        fetchCover(manga)
        return manga
    }

    suspend fun fetchCover(manga: Manga) {
        if (manga.coverUrl.isBlank()) return
        val file = Library.coverFile(manga.id)
        if (file.exists()) return
        runCatching { Net.downloadImage(manga.coverUrl, manga.url, file) }
    }

    /** Atualiza só uma obra. Devolve quantos capítulos novos apareceram. */
    suspend fun refresh(context: Context, manga: Manga): Int {
        return try {
            val fresh = Sources.chapterList(manga.url)
            if (fresh.isEmpty()) throw SourceException("A fonte não listou capítulos.")
            val current = Library.manga(manga.id) ?: return 0
            val (chapters, added) = Library.mergeChapters(current.chapters, fresh, markNew = true)
            Library.update(manga.id) { it.copy(chapters = chapters, lastChecked = System.currentTimeMillis(), lastError = "") }
            if (added.isNotEmpty() && Library.settings.value.autoDownloadNew)
                Downloads.enqueue(context, manga.id, added.map { it.id })
            if (current.coverUrl.isBlank() && fresh.isNotEmpty()) {
                runCatching { Sources.chapterPages(fresh.first().url).first.firstOrNull() }.getOrNull()?.let { cover ->
                    Library.update(manga.id) { it.copy(coverUrl = cover) }
                }
            }
            Library.manga(manga.id)?.let { fetchCover(it) }
            added.size
        } catch (e: Exception) {
            Library.update(manga.id) { it.copy(lastError = e.message ?: "Falha ao verificar") }
            0
        }
    }

    suspend fun checkAll(context: Context): List<Pair<String, Int>> {
        if (_progress.value.running) return emptyList()
        val targets = Library.mangas.value.filter { it.checkUpdates }
        val found = mutableListOf<Pair<String, Int>>()
        var errors = 0
        try {
            targets.forEachIndexed { index, manga ->
                _progress.value = CheckProgress(true, manga.title, index, targets.size)
                val n = refresh(context, manga)
                if (n > 0) found.add(manga.title to n)
                if (Library.manga(manga.id)?.lastError?.isNotBlank() == true) errors++
            }
        } finally {
            _progress.value = CheckProgress()
            val total = found.sumOf { it.second }
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("dd/MM 'às' HH:mm", Locale("pt", "BR")).format(Date(now))
            val summary = buildString {
                append(if (total == 0) "Nenhum capítulo novo" else "$total capítulo(s) novo(s)")
                append(" · $stamp")
                if (errors > 0) append(" · $errors obra(s) com erro")
            }
            Library.updateSettings { it.copy(lastCheck = now, lastCheckSummary = summary) }
        }
        return found
    }
}
